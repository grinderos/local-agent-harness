# Local Agent Harness — журнал реализации

**Последнее обновление:** 2026-12-19  
**Рабочая ветка:** `feature/session-plan`  
**Базовый HEAD для Stage 3:** `facc2003ae132634234d0b222814f2040525f3b6`  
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

Пользователь также подтвердил полный Maven suite после Stage 2 и соответствующего hotfix:

```text
Tests run: 354, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Gate 6 в целом остаётся `NOT PASSED`: для завершения требуется ручной AGENT end-to-end прогон с реальным Maven subprocess под JDK 25 и повторное прохождение проверок файлового scope.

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
| Stage 3 — Maven in PLAN/AGENT research | PREPARED | 2 new tests; expected total 356; awaiting user's Maven run |
| Gate 6 — readiness | NOT PASSED | Manual end-to-end run and file-scope checks remain required |

## 2. Согласованный scope ветки `feature/session-plan`

Пользователь утвердил следующие доработки:

1. Сессия владеет активным планом; PLAN создаёт черновик, AGENT утверждает его при первом выполнении и переиспользует дальше.
2. `/plan new` и `/plan update` управляют созданием новой редакции или обновлением плана на основании истории.
3. Agent получает историю сессии, исходную задачу, актуальный план и результаты предыдущих задач; ContextManager/ConversationCompactor сохраняют важные сведения при сжатии контекста.
4. Maven разрешается в PLAN/AGENT во время исследования, но каждый запуск требует `RUN`.
5. Дополнительные файлы разрешаются только отдельным запросом Agent и подтверждением `ALLOW`; общий лимит scope — 32 файла.
6. Approval timeout — 10 минут; ввод должен читаться через единый ConsoleInput без потери строк после timeout.

Полная спецификация: `SESSION_PLAN_FEATURE_PLAN.md`. Уточнение по семантике PLAN и побочным эффектам Maven: `DEVELOPMENT_PLAN_STAGE3_ADDENDUM.md`.

## 3. Этап 1 — SessionPlanState

**Статус: DONE — Maven suite на 341 тест подтверждён пользователем.**

Добавлено:

- `SessionPlanState` — неизменяемое состояние плана сессии: исходный запрос, план, статус `DRAFT`/`APPROVED`, номер редакции, результаты исследования, названия использованных read tools и история scope extensions.
- `ChatSession.planState` — план является частью immutable session snapshot; сохранена source-compatible восьмиаргументная перегрузка конструктора.
- `ChatSession.withMode`, `withModelSettings`, append message сохраняют план; смена workspace сбрасывает план и связанные права.
- `SessionService.savePlanState`, `approveCurrentPlan`, `clearPlanState` — операции управления планом.
- Добавлены unit tests для модели состояния, сохранения в repository, сохранения плана при смене режима и инвалидации при смене workspace.

Подтверждённый результат пользователя: 341 тест, 0 failures, 0 errors, 1 skipped; `BUILD SUCCESS`.

## 4. Этап 2 — повторное использование плана и история сессии

**Статус: DONE — Maven suite на 354 теста подтверждён пользователем.**

Добавлено:

- Сохранение PLAN результата как `DRAFT` в `ChatSession`; переход PLAN → AGENT не сбрасывает draft.
- Первое выполнение в AGENT запрашивает `APPROVE`; после подтверждения план сохраняется как `APPROVED`.
- Обычные последующие сообщения AGENT используют сохранённые план и research без повторного workspace research, Planner и plan approval.
- `/plan new` и `/plan update` ставят одноразовую команду для следующего непустого `/send`. Команда очищается при смене сессии, режима или workspace; команды обрабатывает Application Layer.
- `SessionPlanState` хранит предыдущую утверждённую редакцию отдельно от текущего draft. При отклонении новой редакции прежний утверждённый план, исходный запрос, версия и scope восстанавливаются.
- Planner получает инструкцию по типу операции, предыдущий план, запрос и историю сессии; старый transcript сессии не переписывается.
- Agent получает закреплённый исходный запрос, текущий запрос, compacted session history и структурированный архив исходов предыдущих задач (file changes, tool outcomes, validations и attention items).
- `ConversationCompactor` умеет безопасно ограничивать историю сессии: старый префикс суммируется, последние сообщения сохраняются; если безопасно уложить контекст нельзя, операция завершается ошибкой без удаления данных.
- Добавлены тесты для lifecycle редакций, PLAN → AGENT, продолжения утверждённого плана, отклонённого `/plan update`, передачи истории Planner/Agent, компактизации и консольных команд.

Первый Maven-прогон выявил две ошибки в тестовых ожиданиях. Исправления внесены в `SessionTranscriptCompactorTest` и prompt Planner. Повторный результат пользователя: 354 теста, 0 failures, 0 errors, 1 skipped; `BUILD SUCCESS`.

## 5. Этап 3 — Maven в PLAN/AGENT research

**Статус: PREPARED — ожидается полный Maven suite пользователя на Java 25.**

Изменения Stage 3:

- `ToolPolicy.forMode(PLAN)` разрешает `RUN_BUILD` вместе с workspace/Git read capabilities. `WRITE_WORKSPACE` и `DELETE_WORKSPACE` по-прежнему запрещены; CHAT по-прежнему не разрешает инструменты.
- `WorkspaceResearchService` передаёт PLAN policy для research loop в PLAN и AGENT. Поэтому `maven` tool доступен в обеих исследовательских фазах, а write tools остаются заблокированы на dispatch.
- Research prompt разрешает запуск только через выделенный `maven` tool, ограниченный существующими целями `compile`, `test`, `package`, без произвольного shell/command execution.
- Каждый вызов Maven продолжает проходить через `ApprovalType.RUN_MAVEN` с точным токеном `RUN`. Запрос подтверждения теперь явно предупреждает, что Maven plugins/project build code могут исполнять произвольный код проекта и создавать/изменять файлы workspace, например `target/`.
- Успешные read tools по-прежнему обязательны для завершения workspace research: один запуск Maven не заменяет фактическое исследование исходников/структуры.
- Существующий `TaskExecutionRecorder` используется без дублирования: Maven tool execution и validation result записываются с фазой `WORKSPACE_RESEARCH`.
- Добавлены тесты на доступность Maven в PLAN policy, запрос `RUN`, запрет запуска после отказа и корректную фазу Maven validation в execution report.

Новых тестов: 2. Ожидаемый полный suite: 356 tests, 0 failures, 0 errors, 1 skipped. Это расчёт до запуска пользователем.

**Граница безопасности:** PLAN запрещает изменения через file write/delete tools Harness. Он не может гарантировать отсутствие побочных эффектов после явно подтверждённого запуска Maven: плагины сборки могут исполнять код и писать в workspace. Это осознанное исключение, явно показанное в запросе `RUN`.

## 6. Следующие этапы

| Этап | Содержание | Статус |
|---|---|---|
| 1 | SessionPlanState и хранение плана в ChatSession | DONE — 341 tests green |
| 2 | Переиспользование утверждённого плана, история Agent, `/plan new`, `/plan update` | DONE — 354 tests green |
| 3 | Maven в PLAN/AGENT research | PREPARED — ожидается Maven на Java 25 |
| 4 | Динамическое расширение файлового scope с `ALLOW` | NOT STARTED |
| 5 | ConsoleInput и timeout approval 10 минут | NOT STARTED |
| 6 | Общая документация, интеграционные и ручные проверки | NOT STARTED |

`pom.xml`, версия приложения и зависимости не изменялись.
