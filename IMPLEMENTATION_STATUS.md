# Local Agent Harness — журнал реализации

**Последнее обновление:** 2026-12-19  
**Рабочая ветка:** `feature/session-plan`  
**Базовый HEAD для Stage 4:** `22d13a9c1c4527e40d011419cfc7bcbb7321710c`  
**Версия проекта:** `1.8.2`  
**Java release:** `25`  
**Build tool:** Maven 3.9.6  
**JSON:** Jackson `2.18.12`  
**Tests:** JUnit Jupiter `5.10.2`

## 1. Подтверждённая база

Пользователь подтвердил полный Maven suite после Stage 1:

```text
Tests run: 341, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Пользователь подтвердил полный Maven suite после Stage 2 и соответствующего hotfix:

```text
Tests run: 354, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

После Stage 3 пользователь сообщил, что повторный прогон hotfix прошёл нормально, и предоставил ручной E2E-протокол на отдельном Maven fixture: PLAN запросил `RUN`, получил и сохранил результат `BUILD FAILED`; затем AGENT запросил `APPROVE`, изменил разрешённый файл, отдельно запросил `RUN` и завершил проверку с `BUILD SUCCESS`. Точный итоговый счётчик полного Maven suite после Stage 3 в сообщении не указан.

Gate 6 в целом остаётся `NOT PASSED`: предстоит проверить динамическое расширение файлового scope, approval timeout и полный набор Gate-сценариев.

| Область | Статус | Комментарий |
|---|---|---|
| Stage 4 — базовый workspace/Agent workflow | DONE | 245 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.1 — context budgets | DONE | 257 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.2 — safe history compaction | DONE | 270 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.3 — task budgets / loop protection | DONE | 286 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.4 — cancellation | DONE | 300 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.5 — structured task results | DONE | 313 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.6 — workflow integration tests | DONE | 320 tests, 0 failures, 0 errors, 1 skipped |
| Stage 1 — session plan state | DONE | 341 tests, 0 failures, 0 errors, 1 skipped |
| Stage 2 — session plan reuse and transcript context | DONE | 354 tests, 0 failures, 0 errors, 1 skipped |
| Stage 3 — Maven in PLAN/AGENT research | DONE | Пользователь подтвердил hotfix и ручной PLAN/AGENT Maven E2E; точный полный suite count не сообщён |
| Stage 4 — dynamic approved file-scope extension | DONE | 372 tests, 0 failures, 0 errors, 1 skipped; ручной E2E allow/reject/persistence подтверждён |
| Gate 6 — readiness | NOT PASSED | Нужны ручные проверки file scope, approval timeout и полный Gate checklist |

## 2. Согласованный scope ветки `feature/session-plan`

Пользователь утвердил следующие доработки:

1. Сессия владеет активным планом; PLAN создаёт черновик, AGENT утверждает его при первом выполнении и переиспользует дальше.
2. `/plan new` и `/plan update` управляют созданием новой редакции или обновлением плана на основании истории.
3. Agent получает историю сессии, исходную задачу, актуальный план и результаты предыдущих задач; ContextManager/ConversationCompactor сохраняют важные сведения при сжатии контекста.
4. Maven разрешается в PLAN/AGENT во время исследования, но каждый запуск требует `RUN`.
5. Дополнительные файлы разрешаются только отдельным запросом Agent и подтверждением `ALLOW`; общий лимит scope — 32 файла.
6. Approval timeout — 10 минут; ввод должен читаться через единый ConsoleInput без потери строк после timeout.

Полная спецификация: `SESSION_PLAN_FEATURE_PLAN.md`. Нормативные уточнения к общей дорожной карте: `DEVELOPMENT_PLAN_STAGE3_ADDENDUM.md` и `DEVELOPMENT_PLAN_STAGE4_ADDENDUM.md`.

## 3. Этап 1 — SessionPlanState

**Статус: DONE — Maven suite на 341 тест подтверждён пользователем.**

Добавлено:

- `SessionPlanState` — неизменяемое состояние плана сессии: исходный запрос, план, статус `DRAFT`/`APPROVED`, номер редакции, результаты исследования, названия использованных read tools и история scope extensions.
- `ChatSession.planState` — план является частью immutable session snapshot; сохранена source-compatible восьмиаргументная перегрузка конструктора.
- `ChatSession.withMode`, `withModelSettings`, append message сохраняют план; смена workspace сбрасывает план и связанные права.
- `SessionService.savePlanState`, `approveCurrentPlan`, `clearPlanState` — операции управления планом.

Подтверждённый результат пользователя: 341 тест, 0 failures, 0 errors, 1 skipped; `BUILD SUCCESS`.

## 4. Этап 2 — повторное использование плана и история сессии

**Статус: DONE — Maven suite на 354 теста подтверждён пользователем.**

Добавлено:

- Сохранение PLAN результата как `DRAFT` в `ChatSession`; переход PLAN → AGENT не сбрасывает draft.
- Первое выполнение в AGENT запрашивает `APPROVE`; после подтверждения план сохраняется как `APPROVED`.
- Обычные последующие сообщения AGENT используют сохранённые план и research без повторного workspace research, Planner и plan approval.
- `/plan new` и `/plan update` ставят одноразовую команду для следующего непустого `/send`; команды обрабатывает Application Layer.
- Новая редакция плана не заменяет последнюю утверждённую до принятия; отклонение восстанавливает прежний план и scope.
- Planner и Agent получают историю сессии, исходную задачу и структурированные результаты предыдущих задач.
- `ConversationCompactor` безопасно ограничивает историю, сохраняя исходный transcript сессии.

Подтверждённый результат пользователя: 354 теста, 0 failures, 0 errors, 1 skipped; `BUILD SUCCESS`.

## 5. Этап 3 — Maven в PLAN/AGENT research

**Статус: DONE — пользователь подтвердил hotfix и приложил ручной E2E-протокол PLAN/AGENT.**

Добавлено:

- `ToolPolicy.forMode(PLAN)` разрешает `RUN_BUILD`, сохраняя запрет `WRITE_WORKSPACE` и `DELETE_WORKSPACE`.
- Maven доступен через отдельный ограниченный tool в PLAN/AGENT Research; каждый запуск требует `RUN`.
- Approval предупреждает, что Maven plugins и project build code могут исполнять код проекта и изменять файлы workspace.
- Maven tool execution и validation result записываются с фазой `WORKSPACE_RESEARCH`.
- Пользовательский E2E-протокол подтвердил: PLAN — `RUN` → `BUILD FAILED` отображён в отчёте; AGENT — `APPROVE` плана → файл изменён в пределах scope → `RUN` → `BUILD SUCCESS`.

В исходном Maven-прогоне Stage 3 были три устаревших тестовых ожидания. Они исправлены отдельным hotfix без изменения production-кода Stage 3. Точный итоговый счётчик полного Maven suite после hotfix пользователь в сообщении не указал.

## 6. Этап 4 — динамическое расширение файлового scope

**Статус: DONE — полный Maven suite и основные ручные E2E-сценарии подтверждены пользователем.**

Подтверждённый результат пользователя на Java 25:

```text
Tests run: 372, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Ручной E2E-протокол подтвердил одобренное расширение через `ALLOW`, отказ через `CANCEL` без изменения файлов, сохранение расширенного scope для следующей задачи той же сессии и отдельное подтверждение `RUN` для Maven. Лимит 32 файла покрыт автоматическими тестами; отдельного ручного прогона лимита в приложенном протоколе нет.

Подготовлено:

- Новый Agent-only tool `request_scope_extension` запрашивает ровно те дополнительные workspace-relative пути, которые нужны модели, и требует конкретное обоснование.
- Перед запросом `ALLOW` все пути проверяются на допустимый формат, принадлежность workspace, отсутствие wildcard/`..`/`.git`, корректную файловую цель, дубликаты и лимит.
- `WorkspaceChangeScope` становится динамическим и синхронизированным. Новые пути добавляются только после успешного пользовательского approval и успешного сохранения аудита.
- `ApprovalType.EXTEND_FILE_SCOPE` использует точный токен `ALLOW`. Отклонение не меняет ни runtime scope, ни `SessionPlanState`.
- `SessionPlanState.scopeExtensions` хранит утверждённые пути, причину и время подтверждения. Обновлённое состояние сохраняется в сессии сразу после согласия, до использования новых прав.
- Общий предел первоначального и дополнительно разрешённого scope остаётся 32 файла. Новая редакция плана не наследует старые extensions.
- Итоговый `TaskSnapshot.plan` отражает scope после расширений. Отказ `ALLOW` фиксируется как `APPROVAL_REJECTED` в execution report.
- В реестре без session-state committer инструмент расширения не регистрируется — совместимые прямые вызовы fail closed.

Фактический результат полного suite: 372 теста, 0 failures, 0 errors, 1 skipped; `BUILD SUCCESS`. Расчёт `356 + 16` совпал с фактическим счётчиком.

## 7. Замечания по результатам ручного Stage 4 E2E

1. **Агрегация validation в TaskExecutionReport.** В нескольких задачах первый запуск Maven завершился `BUILD FAILED`, после исправления повторный запуск завершился `BUILD SUCCESS`, но итог остался `PARTIAL_SUCCESS`, а первоначальная ошибка продолжила отображаться в `Needs attention`. История попыток должна сохраняться, однако финальный статус и активные замечания должны учитывать последнюю validation по соответствующей проверке. Исправить до Gate 6.
2. **Устаревший research-контекст в продолжениях сессии.** В последующих задачах итоговый `Research Summary` повторял прежний `BUILD FAILED` по `Summarizer.add`, хотя код уже был исправлен и более поздний `mvn test` прошёл. Исторический результат нужно явно маркировать как предыдущую попытку и не выдавать его за актуальное состояние workspace.

Эти замечания не блокируют приёмку Stage 4 scope extension, но должны быть закрыты и проверены в рамках Stage 6 / Gate 6.

## 8. Следующие этапы

| Этап | Содержание | Статус |
|---|---|---|
| 1 | SessionPlanState и хранение плана в ChatSession | DONE — 341 tests green |
| 2 | Переиспользование утверждённого плана, история Agent, `/plan new`, `/plan update` | DONE — 354 tests green |
| 3 | Maven в PLAN/AGENT research | DONE — ручной PLAN/AGENT E2E подтверждён |
| 4 | Динамическое расширение файлового scope с `ALLOW` | DONE — 372 tests green; ручные allow/reject/persistence подтверждены |
| 5 | ConsoleInput и timeout approval 10 минут | NOT STARTED |
| 6 | Общая документация, интеграционные и ручные проверки | NOT STARTED |

`pom.xml`, версия приложения и зависимости не изменялись. Обнаруженные замечания к агрегации validation и актуальности research summary зафиксированы выше; production-код для их исправления в рамках приёмки Stage 4 не менялся.
