# Local Agent Harness — журнал реализации

**Последнее обновление:** 2026-12-20  
**Рабочая ветка:** `feature/tool-call-deduplicator`  
**Базовый HEAD для подготовленного набора изменений:** `7ab97bdb2ba6cb09f321f8bc11b55f180f926a84`  
**Версия проекта:** `1.8.2`  
**Java release:** `25`  
**Build tool:** Maven `3.9.6`  
**JSON:** Jackson `2.18.12`  
**Tests:** JUnit Jupiter `5.10.2`

> Изменения из `DEVELOPMENT_PLAN_STAGE5_TASK_CONTEXT_ADDENDUM.md` подготовлены локально в ZIP. Они не записаны в GitHub. Maven suite и ручная проверка именно этого набора пока не выполнялись.

## 1. Подтверждённая база

Пользователь подтвердил следующие полные Maven suite:

| Этап | Результат |
|---|---:|
| Stage 1 | 341 tests, 0 failures, 0 errors, 1 skipped |
| Stage 2 | 354 tests, 0 failures, 0 errors, 1 skipped |
| Session Plan Stage 4 — dynamic approved file-scope extension | 372 tests, 0 failures, 0 errors, 1 skipped |
| ConsoleInput / approval timeout changes | 379 tests, 0 failures, 0 errors, 1 skipped |
| Research-efficiency hotfix | 382 tests, 0 failures, 0 errors, 1 skipped |
| Tool result deduplication hotfix | 398 tests, 0 failures, 0 errors, 1 skipped |

После Stage 3 пользователь также подтвердил ручной E2E: PLAN запросил `RUN` и показал `BUILD FAILED`; затем AGENT запросил `APPROVE`, изменил разрешённый файл, отдельно запросил `RUN` и получил `BUILD SUCCESS`. Точный полный suite count после Stage 3 не сообщался.

Gate 6 в целом остаётся `NOT PASSED`.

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
| Session Plan Stage 3 — Maven in PLAN/AGENT research | DONE | Ручной PLAN/AGENT Maven E2E подтверждён |
| Session Plan Stage 4 — dynamic approved file-scope extension | DONE | 372 tests; ручные allow/reject/persistence подтверждены |
| Console Upgrade Stage 5 — ConsoleInput / approval timeout | MAVEN PASSED; MANUAL PENDING | 379 tests; полный ручной timeout 10 минут не подтверждён |
| Research efficiency refinement | MAVEN PASSED; MANUAL PENDING | 382 tests; минимальная стратегия проверена не полностью |
| Tool result deduplication — исходная реализация | MAVEN PASSED; MANUAL PARTIAL | 398 tests; пользовательский лог подтвердил дедуп внутри Research, но выявил межфазную проблему |
| Stage 5 task-context continuity / research-only completion | PREPARED; MAVEN PENDING | Подготовлен текущий ZIP; нужны Maven и ручная проверка |
| Gate 6 — readiness | NOT PASSED | Нужны исправления отчётности/research summary, ручные проверки и полный Gate checklist |

## 2. Согласованный scope Session Plan

1. Сессия владеет активным планом; PLAN создаёт черновик, AGENT утверждает его при первом выполнении и переиспользует дальше.
2. `/plan new` и `/plan update` управляют новой редакцией или обновлением плана на основании истории.
3. Agent получает историю сессии, исходную задачу, актуальный план и результаты предыдущих задач; ContextManager/ConversationCompactor сохраняют важные сведения при сжатии контекста.
4. Maven разрешается в PLAN/AGENT во время исследования, но каждый запуск требует `RUN`.
5. Дополнительные файлы разрешаются только отдельным запросом Agent и подтверждением `ALLOW`; общий лимит scope — 32 файла.
6. Approval timeout — 10 минут; ввод читается через единый `ConsoleInput` без потери строк после timeout.
7. Исследование, планирование и выполнение должны выбирать минимальный набор действий. Полный scan выполняется только по явной просьбе; известные пути читаются напрямую; дополнительные файлы читаются по конкретной необходимости.

Полная спецификация: `SESSION_PLAN_FEATURE_PLAN.md`. Нормативные уточнения: `DEVELOPMENT_PLAN_STAGE3_ADDENDUM.md`, `DEVELOPMENT_PLAN_STAGE4_ADDENDUM.md`, `DEVELOPMENT_PLAN_STAGE5_ADDENDUM.md` и новый `DEVELOPMENT_PLAN_STAGE5_TASK_CONTEXT_ADDENDUM.md`.

## 3. Этап 1 — SessionPlanState

**Статус: DONE — Maven suite на 341 тест подтверждён пользователем.**

Добавлено:

- `SessionPlanState` — immutable состояние плана: исходный запрос, план, статус `DRAFT`/`APPROVED`, номер редакции, результаты исследования и история scope extensions.
- `ChatSession.planState` — план включён в immutable session snapshot; сохранена source-compatible перегрузка конструктора.
- Смена workspace сбрасывает план и связанные права; смена режима/модели и append message сохраняют его.
- `SessionService` предоставляет операции сохранения, подтверждения и сброса плана.

## 4. Этап 2 — повторное использование плана и история сессии

**Статус: DONE — Maven suite на 354 теста подтверждён пользователем.**

Добавлено:

- PLAN сохраняет draft в `ChatSession`; переход PLAN → AGENT не сбрасывает draft.
- Первое выполнение AGENT запрашивает `APPROVE`; после подтверждения план становится `APPROVED`.
- Последующие сообщения используют сохранённые план и research без повторного исследования и plan approval.
- `/plan new` и `/plan update` обрабатываются Application Layer.
- Новая редакция не заменяет последнюю утверждённую до принятия; отклонение восстанавливает прежний план и scope.
- Planner и Agent получают историю сессии и структурированные результаты предыдущих задач.
- `ConversationCompactor` ограничивает историю, не переписывая исходный transcript сессии.

## 5. Этап 3 — Maven в PLAN/AGENT research

**Статус: DONE — пользователь подтвердил hotfix и ручной E2E.**

- `ToolPolicy.forMode(PLAN)` разрешает `RUN_BUILD`, сохраняя запрет `WRITE_WORKSPACE` и `DELETE_WORKSPACE`.
- Maven доступен через отдельный ограниченный tool; каждый запуск требует `RUN`.
- Approval предупреждает, что Maven plugins и project build code могут исполнять код проекта и изменять файлы workspace.
- Maven tool execution и validation result записываются с фазой `WORKSPACE_RESEARCH`.

## 6. Этап 4 — динамическое расширение файлового scope

**Статус: DONE — полный Maven suite и основные ручные E2E-сценарии подтверждены.**

Подтверждённый результат пользователя:

```text
Tests run: 372, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Ручной E2E подтвердил одобренное расширение через `ALLOW`, отказ через `CANCEL` без изменения файлов, сохранение расширенного scope для следующей задачи той же сессии и отдельное подтверждение `RUN` для Maven. Лимит 32 файла покрыт автоматическими тестами; отдельного ручного прогона лимита не было.

Реализован Agent-only tool `request_scope_extension`; пути валидируются до approval; `WorkspaceChangeScope` расширяется только после `ALLOW` и успешного сохранения audit/session state. Общий предел — 32 файла. Отказ фиксируется в execution report и не меняет runtime scope.

## 7. Замечания по результатам ручного Stage 4 E2E

1. **Агрегация validation в TaskExecutionReport.** Когда первый Maven запуск завершился `BUILD FAILED`, а повторный — `BUILD SUCCESS`, итог оставался `PARTIAL_SUCCESS`, а первоначальная ошибка продолжала отображаться в `Needs attention`. История попыток должна сохраняться, но итоговый статус и активные замечания должны учитывать последнюю validation по соответствующей проверке.
2. **Устаревший research-контекст в продолжениях сессии.** В последующих задачах `Research Summary` повторял прежний `BUILD FAILED`, даже когда код исправлен и более поздний `mvn test` прошёл. Исторический результат нужно маркировать как предыдущую попытку, а не как актуальное состояние workspace.

Оба замечания остаются открытыми и должны быть закрыты до Gate 6.

## 8. Stage 5 — единый ConsoleInput и timeout approval

**Статус: MAVEN PASSED; MANUAL PENDING.**

- Добавлен `ConsoleInput` — единственный владелец чтения физических строк. Один daemon reader читает `System.in` и помещает события строк в FIFO-очередь.
- `ConsoleApplication` и `ConsoleApprovalHandler` получают строки через один экземпляр `ConsoleInput`, создаваемый в `Main`.
- Approval-чтение приостанавливает выдачу строк ожидающему REPL-чтению, получает следующую строку из общей очереди и имеет отдельный deadline.
- По умолчанию подтверждение ожидается 10 минут. По timeout операция отклоняется; строка после deadline остаётся доступной обычному REPL.
- Поддерживается cancellation; `TaskBudgetApprovalHandler` исключает ожидание человеческого решения из активного времени задачи.
- Старые конструкторы с `Scanner` сохранены как deprecated compatibility overloads; production bootstrap использует `ConsoleInput(System.in)`.

Подтверждённый результат пользователя:

```text
Tests run: 379, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Ручная проверка полного 10-минутного timeout и сохранения следующей строки не предоставлена.

## 9. Research efficiency refinement

**Статус: MAVEN PASSED; MANUAL PENDING.**

- Явно запрошенный Maven/test/compile/package должен быть первым tool call Research; до него не выполняется listing/search/read.
- Для диагностики после Maven читаются только failing test и непосредственно связанный source; связанные файлы — при конкретной необходимости.
- Явно названный путь читается напрямую; широкий scan выполняется только по прямому запросу.
- Maven-only verification допускает Maven как достаточное evidence; искусственное чтение файлов не требуется.
- Planner ограничен минимальными действиями и не добавляет широкое исследование/повтор уже сделанных проверок.
- Execution prompt требует переиспользовать research evidence и не перечитывать несвязанные файлы.

Первый прогон после изменений имел 4 failures из-за тестовых проверок text-block prompts и ошибочного учёта отклонённого `RUN`. После hotfix пользователь подтвердил:

```text
Tests run: 382, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Ручной прогон четырёх сценариев подтвердил Maven-first и прямое чтение названного файла, но показал, что Research и Execution используют независимые Agent histories. Это ограничение адресуется следующим пунктом.

## 10. Tool result deduplication — исходная реализация

**Статус: MAVEN PASSED; MANUAL PARTIAL.**

- Дедупликация разрешена только для `READ_WORKSPACE` и `READ_GIT`: `list_directory`, `read_file`, `search_files`, `search_in_files`, `git_status`, `git_diff`.
- `WRITE_WORKSPACE`, `DELETE_WORKSPACE`, `RUN_BUILD` и `REQUEST_SCOPE_EXTENSION` исключены.
- Инструмент физически выполняется повторно; дедупликация не является filesystem cache.
- Функция, аргументы и фактический результат должны совпадать точно. Новый tool result заменяется pointer `[HARNESS_TOOL_RESULT_REFERENCE:<toolCallId>]` только если полное исходное содержимое остаётся доступно в текущей истории.
- Изменившееся содержимое, другая функция/аргументы, усечённый/ошибочный результат или отсутствующий источник не дедуплицируются.
- `ConversationCompactor` и `ToolResultDeduplicator` восстанавливают полный источник, если compaction удалил сообщение, на которое ссылается pointer.

Пользователь подтвердил Maven suite:

```text
Tests run: 398, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Ручной лог показал: два одинаковых `read_file` вызова внутри Research были физически выполнены, первый результат остался полным, второй стал pointer. Но затем Planner создал бессмысленный план чтения, запросил `APPROVE`, а Execution начал третье чтение. TaskBudget заблокировал его как третий одинаковый вызов всей задачи. Это не ошибка самого алгоритма pointer, а несогласованность между жизненным циклом фаз и областью действия loop guard.

## 11. Stage 5 — непрерывность контекста задачи и research-only completion

**Статус: PREPARED; Maven и ручная проверка ожидаются.**

Подготовленный ZIP добавляет:

- `AgentConversationContext` — task-scoped transcript и общий экземпляр `ToolResultDeduplicator`.
- Research Agent сохраняет в нём assistant/tool сообщения и возвращает его через `WorkspaceResearchResult`.
- Execution Agent продолжает тот же transcript и использует тот же deduplicator; прежний полный результат доступен как источник pointer. Перед Execution исходный Research prompt заменяется historical marker, чтобы старые read-only ограничения не конфликтовали с утверждённым планом. Research summary не копируется повторно в execution prompt, если уже есть в transcript. Повторный tool call всё равно физически выполняется; изменившийся результат отправляется полностью.
- `TaskBudget` остаётся общим для задачи: deadline и суммарный лимит tool calls не сбрасываются. Сбрасывается только identical-call guard при начале новой Agent-фазы, поскольку ограничение модельного цикла должно быть локальным для Research или Execution.
- `TaskPlanner` может вернуть пустой `AgentPlan`, когда Research уже выполнил все запрошенные операции и никакая дальнейшая работа не требуется (например, информационный вопрос или явно запрошенный и одобренный Maven/test check). Пустой plan не может содержать file scope.
- `TaskManager` завершает такую задачу из `PLANNING` в `COMPLETED`, не создавая draft `SessionPlanState`, не запрашивая `APPROVE` и не запуская Execution.
- `ApplicationMessageService` возвращает прямой ответ Research и не отображает фиктивный `Approved session plan`/draft.
- Для обычной задачи с изменениями остаются прежние plan approval, scope enforcement, динамическое расширение и Execution.

Добавлено 8 новых тестовых методов: совместная история/dedup между Agent-фазами; сброс phase-local loop guard при сохранении общего бюджета; research-only план и запрет scope; research-only AGENT/PLAN workflow и корректный пользовательский ответ; передача research evidence в Execution.

Базовый suite после предыдущего dedup hotfix — 398 тестов; при добавлении восьми тестовых методов ожидается 406 тестов. Это арифметический прогноз, а не результат запуска. Maven/Java 25 для подготовленного набора не запускались.

Спецификация и ручные сценарии: `DEVELOPMENT_PLAN_STAGE5_TASK_CONTEXT_ADDENDUM.md`.

## 12. Следующие этапы

| Этап | Содержание | Статус |
|---|---|---|
| Session Plan 1 | SessionPlanState и хранение плана в ChatSession | DONE — 341 tests green |
| Session Plan 2 | Переиспользование утверждённого плана, история Agent, `/plan new`, `/plan update` | DONE — 354 tests green |
| Session Plan 3 | Maven в PLAN/AGENT research | DONE — ручной PLAN/AGENT E2E подтверждён |
| Session Plan 4 | Динамическое расширение файлового scope с `ALLOW` | DONE — 372 tests green; ручные сценарии подтверждены |
| Console Upgrade Stage 5 | ConsoleInput, approval timeout 10 минут | 379 tests green; manual timeout E2E pending |
| Research efficiency | Минимальная стратегия исследования | 382 tests green; manual pending |
| Tool result deduplication | Сокращение повторных read-only tool outputs | 398 tests green; manual partial |
| Task context continuity / research-only | Общий transcript между фазами и завершение информационной задачи без plan approval | PREPARED — Maven/manual pending |
| Gate 6 | Отчётность, актуальность research summary, безопасность и полный E2E checklist | NOT PASSED |

`pom.xml`, версия приложения и зависимости этим набором изменений не меняются.
