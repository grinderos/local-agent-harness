# Local Agent Harness — журнал реализации

**Последнее обновление:** 2026-12-19  
**Рабочая ветка:** `feature/console-upgrade`  
**HEAD перед текущей доработкой research efficiency:** `dc20085dbf209c5c193be19d5293a75102ced47b`  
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

Gate 6 в целом остаётся `NOT PASSED`: предстоит закрыть замечания к validation/research summary, проверить approval timeout и выполнить полный Gate checklist.

| Область | Статус | Комментарий |
|---|---|---|
| Stage 4 — базовый workspace/Agent workflow | DONE | 245 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.1 — context budgets | DONE | 257 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.2 — safe history compaction | DONE | 270 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.3 — task budgets / loop protection | DONE | 286 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.4 — cancellation | DONE | 300 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.5 — structured task results | DONE | 313 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.6 — workflow integration tests | DONE | 320 tests, 0 failures, 0 errors, 1 skipped |
| Session Plan Stage 1 | DONE | 341 tests, 0 failures, 0 errors, 1 skipped |
| Session Plan Stage 2 | DONE | 354 tests, 0 failures, 0 errors, 1 skipped |
| Session Plan Stage 3 — Maven in PLAN/AGENT research | DONE | Пользователь подтвердил hotfix и ручной PLAN/AGENT Maven E2E; точный полный suite count не сообщён |
| Session Plan Stage 4 — dynamic approved file-scope extension | DONE | 372 tests, 0 failures, 0 errors, 1 skipped; ручной E2E allow/reject/persistence подтверждён |
| Console Upgrade Stage 5 — ConsoleInput / approval timeout | MAVEN PASSED; MANUAL PENDING | Пользователь подтвердил 379 tests, 0 failures/errors, 1 skipped; ручной E2E с timeout и сохранением следующей строки не предоставлен |
| Research efficiency refinement | HOTFIX PREPARED; LAST MAVEN FAILED | Пользовательский прогон: 382 tests, 4 failures, 0 errors, 1 skipped; исправления подготовлены, повторный Maven ещё не подтверждён |
| Gate 6 — readiness | NOT PASSED | Нужны исправления отчётности/research summary, ручная проверка timeout и полный Gate checklist |

## 2. Согласованный scope Session Plan

1. Сессия владеет активным планом; PLAN создаёт черновик, AGENT утверждает его при первом выполнении и переиспользует дальше.
2. `/plan new` и `/plan update` управляют созданием новой редакции или обновлением плана на основании истории.
3. Agent получает историю сессии, исходную задачу, актуальный план и результаты предыдущих задач; ContextManager/ConversationCompactor сохраняют важные сведения при сжатии контекста.
4. Maven разрешается в PLAN/AGENT во время исследования, но каждый запуск требует `RUN`.
5. Дополнительные файлы разрешаются только отдельным запросом Agent и подтверждением `ALLOW`; общий лимит scope — 32 файла.
6. Approval timeout — 10 минут; ввод читается через единый `ConsoleInput` без потери строк после timeout.
7. Исследование, планирование и выполнение должны выбирать минимальный набор действий, достаточный для запроса пользователя. Полный scan выполняется только по явной просьбе; известные пути читаются напрямую; дополнительные файлы читаются по конкретной необходимости.

Полная спецификация: `SESSION_PLAN_FEATURE_PLAN.md`. Нормативные уточнения к общей дорожной карте: `DEVELOPMENT_PLAN_STAGE3_ADDENDUM.md`, `DEVELOPMENT_PLAN_STAGE4_ADDENDUM.md` и `DEVELOPMENT_PLAN_STAGE5_ADDENDUM.md`.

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

Реализован Agent-only tool `request_scope_extension`; пути валидируются до approval; `WorkspaceChangeScope` расширяется только после `ALLOW` и успешного сохранения audit/session state; расширение сохраняется в `SessionPlanState.scopeExtensions`. Общий предел — 32 файла. Отказ фиксируется в execution report и не меняет runtime scope. В реестре без session-state committer инструмент не регистрируется.

Фактический результат полного suite: 372 теста, 0 failures, 0 errors, 1 skipped; `BUILD SUCCESS`.

## 7. Замечания по результатам ручного Stage 4 E2E

1. **Агрегация validation в TaskExecutionReport.** В нескольких задачах первый запуск Maven завершился `BUILD FAILED`, после исправления повторный запуск завершился `BUILD SUCCESS`, но итог остался `PARTIAL_SUCCESS`, а первоначальная ошибка продолжила отображаться в `Needs attention`. История попыток должна сохраняться, однако финальный статус и активные замечания должны учитывать последнюю validation по соответствующей проверке. Исправить до Gate 6.
2. **Устаревший research-контекст в продолжениях сессии.** В последующих задачах итоговый `Research Summary` повторял прежний `BUILD FAILED`, хотя код уже был исправлен и более поздний `mvn test` прошёл. Исторический результат нужно явно маркировать как предыдущую попытку и не выдавать его за актуальное состояние workspace.

Эти замечания не блокируют приёмку Stage 4 scope extension, но должны быть закрыты и проверены в рамках Stage 6 / Gate 6.

## 8. Stage 5 — единый ConsoleInput и timeout approval

**Статус: MAVEN PASSED; MANUAL PENDING.**

Подготовлены и применены изменения:

- Добавлен `ConsoleInput` — единственный владелец чтения физических строк. Один daemon reader читает `System.in` и помещает события строк в FIFO-очередь.
- `ConsoleApplication` и `ConsoleApprovalHandler` получают строки только через один экземпляр `ConsoleInput`. `Main` создаёт этот экземпляр и передаёт обоим Console-компонентам.
- Approval-чтение приостанавливает выдачу строк ожидающему обычному REPL-чтению, получает следующую строку из общей очереди и имеет отдельный deadline.
- По умолчанию подтверждение ожидается 10 минут. По timeout операция отклоняется. Строка, поступившая после deadline, не потребляется approval handler и остаётся доступной обычному REPL.
- Approval-чтение поддерживает `CancellationToken`; отмена пробуждает ожидание. `TaskBudgetApprovalHandler` продолжает приостанавливать активное время задачи на период человеческого решения.
- Добавлены тесты FIFO/разделения normal и approval input, приоритета approval над уже ожидающим REPL, сохранения следующей строки после timeout, rejection по timeout и пробуждения по cancellation.
- Старые конструкторы с `Scanner` оставлены как deprecated compatibility overloads; production bootstrap использует только `ConsoleInput(System.in)`.

Подтверждённый результат пользователя на Java 25:

```text
Tests run: 379, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Ручная проверка полного 10-минутного timeout и сохранения следующей строки пока не подтверждена; это остаётся условием закрытия Stage 5.

## 9. Research efficiency refinement

**Статус: HOTFIX PREPARED — последний Maven suite завершился с 4 failures; исправления подготовлены, повторный прогон не подтверждён.**

Причина замечания: research phase запускалась до Planner, а первоначальный prompt предлагал начинать с directory structure. Дополнительно `WorkspaceResearchService` требовал хотя бы один file read/search tool даже для задачи, где пользователь просил только выполнить Maven и сообщить результат.

Подготовленные изменения:

- `WorkspaceResearchService`: новая минимальная стратегия. Явно запрошенный Maven/test/compile/package должен быть первым tool call. Для диагностики после Maven читаются только failing test и связанный source; при явно названном пути он читается напрямую; полный scan — только по прямому запросу.
- Условие research evidence расширено: достаточно успешного релевантного workspace tool (`list_directory`, `read_file`, search, Git status/diff или Maven). Поэтому Maven-only verification не вынуждает модель читать несвязанные файлы.
- `TaskPlanner`: не добавляет широкое исследование, speculative refactoring или повтор уже выполненных проверок; дополнительная inspection должна быть узкой и обоснованной.
- `AgentTaskServiceFactory`: execution Agent получает инструкции переиспользовать research, читать только необходимые файлы и не сканировать проект по умолчанию.
- Добавлены три новых тестовых метода: Maven-only research, прямое чтение указанного файла без directory listing и проверка минимальной стратегии execution prompt. `TaskPlannerResearchTest` усилен проверками системного prompt.

Первый пользовательский прогон: **382 tests, 4 failures, 0 errors, 1 skipped**. Три падения оказались чувствительны к переводам строк в Java text blocks; проверки исправлены нормализацией whitespace. Четвёртое выявило дефект учёта: отклонённый пользователем Maven возвращался из `MavenTool` как обычный результат и ошибочно попадал в `executedToolNames`. Теперь отказ подтверждения представлен отдельным `ToolExecutionRejectedException`, который `Agent` передаёт модели как штатный отказ и не учитывает как выполненный tool. Существующий integration test проверяет, что после отказа в списке остаётся только реально выполненный `list_directory`.

После hotfix ожидается тот же suite: **382 теста** (379 подтверждённых ранее + 3 новых метода), 0 failures/errors и прежний 1 skipped. Это ожидание, не результат Maven.

## 10. Следующие этапы

| Этап | Содержание | Статус |
|---|---|---|
| Session Plan 1 | SessionPlanState и хранение плана в ChatSession | DONE — 341 tests green |
| Session Plan 2 | Переиспользование утверждённого плана, история Agent, `/plan new`, `/plan update` | DONE — 354 tests green |
| Session Plan 3 | Maven в PLAN/AGENT research | DONE — ручной PLAN/AGENT E2E подтверждён |
| Session Plan 4 | Динамическое расширение файлового scope с `ALLOW` | DONE — 372 tests green; ручные allow/reject/persistence подтверждены |
| Console Upgrade 5 | ConsoleInput, approval timeout 10 минут, минимально необходимое исследование | ConsoleInput: 379 tests green; research refinement: hotfix prepared after a 382-test run with 4 failures; manual timeout E2E pending |
| Gate 6 | Исправления отчётности/research summary, документация, интеграционные и ручные проверки | NOT STARTED |

`pom.xml`, версия приложения и зависимости не изменялись. Первый полный Maven suite для research-efficiency refinement запускался пользователем (382 tests, 4 failures); повторный прогон после hotfix ещё не предоставлен. Полный Gate 6 остаётся `NOT PASSED`.
