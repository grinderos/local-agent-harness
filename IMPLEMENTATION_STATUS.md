# Local Agent Harness — журнал реализации

**Дата первичной фиксации:** 2026-12-13  
**Последнее обновление:** 2026-12-16  
**Рабочая ветка:** `feature/structured-task-results`  
**Базовый HEAD ветки:** `032d151c13e16edbb650fedf815010d59ba51156`  
**Базовая ветка:** `develop`  
**План разработки:** [`DEVELOPMENT_PLAN.md`](DEVELOPMENT_PLAN.md)  
**Назначение:** фиксировать фактическое состояние проекта, результаты проверок и незакрытые ограничения.

> Статус `DONE` присваивается после пользовательского подтверждения полного Maven suite на Java 25 и предусмотренных для этапа проверок. Ограничения текущего интерфейса фиксируются отдельно и не должны скрываться за статусом этапа.

---

## 1. Текущая базовая точка

| Параметр | Значение |
|---|---|
| Репозиторий | `grinderos/local-agent-harness` |
| Рабочая ветка | `feature/structured-task-results` |
| HEAD на момент начала Stage 5.5 | `032d151c13e16edbb650fedf815010d59ba51156` |
| База ветки | `develop` (`032d151c13e16edbb650fedf815010d59ba51156`) |
| Версия проекта | `1.7.0` |
| Java release | `25` |
| Build tool | Maven |
| JSON | Jackson `2.18.12` |
| Unit tests | JUnit Jupiter `5.10.2` |

`feature/structured-task-results` создана от актуального `develop`. На момент начала Stage 5.5 обе ветки указывали на один HEAD. Версия `1.7.0` была включена в `develop`; на этом этапе номер версии не меняется.

Изменения Stage 5.5 подготовлены локальным пакетом и ещё не отправлены в GitHub. Базовый HEAD в таблице не является новым commit SHA: исходники Stage 5.5 пока не закоммичены.

### Последние пользовательские результаты Maven

| Этап | Результат |
|---|---|
| Stage 4 | `245 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |
| Stage 5.1 | `257 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |
| Stage 5.2 | `270 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |
| Stage 5.3 | `286 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |
| Stage 5.4 | `300 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |

Результаты сообщены пользователем после запусков на Java 25. Stage 5.4 был успешно объединён в `develop`; полный Maven suite на обновлённом `develop` также прошёл: `300 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS`.

---

## 2. Реализовано и проверено пользователем

| Область | Реализация | Статус |
|---|---|---|
| Базовый проект | Java 25, Maven, Jackson, JUnit | DONE |
| API клиентов | `ChatClient`, Ollama и PolyStrata | DONE |
| Конфигурация | `AppConfig`, `ModelProvider`, `ModelSettings`; настройки из environment | DONE — базовый вариант |
| Tool Calling / Agent Loop | Tool DTO, Registry, loop с лимитом итераций | DONE |
| Tool capabilities / ToolPolicy | CHAT / PLAN / AGENT; fail-closed классификация и проверки при dispatch | DONE |
| Workspace tools | list/read/search/create/write/patch/delete, Git status/diff, Maven | DONE — базовый вариант |
| Approval | Общий `ApprovalHandler`, Console adapter, подтверждение delete/Maven | DONE |
| Plan approval | Planner → approval → Agent только при одобрении | DONE |
| Сессии и Application Layer | `ChatSession`, repositories, services, события | DONE — in-memory вариант |
| Console REPL | Управление сессиями, workspace, provider/model, режимами CHAT / PLAN / AGENT | DONE |
| Stage 4 | Workspace research, Planner findings, TaskManager state machine, Agent completion и ручной AGENT workflow | DONE — 245 тестов |
| Stage 5.1 | Общий `ContextManager`, serialized request budgets, tool-output/diagnostic truncation | DONE — 257 тестов |
| Stage 5.2 | Безопасное сжатие завершённых Agent tool cycles и отдельная компактная история для CHAT | DONE — 270 тестов |
| Stage 5.3 | Общий task budget, tool-call limits, повторные вызовы, пауза бюджета на approvals | DONE — 286 тестов |
| Stage 5.4 | Сквозная отмена задач: Application Layer, Agent, HTTP-клиенты и дерево процессов | DONE — 300 тестов |
| Stage 5.5 | Structured Task Results и диагностика частичного выполнения | IN PROGRESS — 13 новых тестов подготовлено, Maven проверка ожидается |

### Stage 5.1 — Context budgets

- Введены character-based лимиты сериализованного `ChatRequest`, включая message history и tool definitions.
- `CHAT`, Planner, Workspace Research и Agent используют общий `ContextManager`.
- При превышении общего request budget Harness возвращает явную ошибку вместо молчаливого удаления сообщений.
- Tool results и диагностические arguments усекаются с явной отметкой.
- Пользователь сообщил `257 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS`.

### Stage 5.2 — Safe history compaction

- AGENT сохраняет исходную задачу и утверждённый план, сжимает только завершённые последовательности assistant tool call / tool results и не разрывает незавершённые цепочки.
- CHAT передаёт модели компактную историю, не изменяя полную историю `ChatSession`.
- Историческая суммаризация выполняется без доступных tools; распространённые шаблоны секретов маскируются перед отправкой суммаризатору.
- Историческая сводка рассматривается как недоверенный контекст, а не как новая инструкция.
- Пользователь сообщил `270 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS`.
- Изменения Stage 5.2 находятся в коммите `c66d47bd7fb7fa909f965c82d708b3abef823803`.

### Stage 5.3 — Task budgets and loop protection

- Один `TaskBudget` используется для Workspace Research, Planner и Agent execution.
- Ограничены активное время задачи и общее количество tool calls; повторные идентичные вызовы ограничены по fingerprint имени инструмента и канонизированных аргументов.
- Повторные вызовы и превышение общего бюджета проверяются до dispatch; группа tool calls резервируется целиком.
- Время ожидания plan/delete/Maven approvals не расходуется в active deadline.
- Лимит одинаковых вызовов независим от общего лимита tool calls.
- Пользователь подтвердил `286 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` на Java 25.
- Изменения Stage 5.3 находятся в коммите `c225b696750528114d656508fe5d04462b83991a`.

---

## 3. Stage 5.4 — Cancellation

**Статус: DONE.** Пользователь сообщил результат полного Maven suite: `300 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` на Java 25 / Windows.

### Реализовано

- `CancellationToken` обеспечивает потокобезопасный запрос отмены, проверку состояния и регистрацию callback-ов для разблокировки ресурсов.
- `TaskManager.cancelTask(sessionId)` запрашивает отмену активной PLAN/AGENT задачи. `ApplicationMessageService.cancelTask(sessionId)` предоставляет этот use case frontend-слою.
- Токен принадлежит одной задаче и передаётся через общий `TaskBudget` в Workspace Research, Planner и Agent.
- Отмена HTTP-запросов реализована через `HttpClient.sendAsync()` и cancellation callback, вызывающий `CompletableFuture.cancel(true)`, для Ollama и PolyStrata.
- Отмена Maven/Git процесса завершает процесс и обнаруженные дочерние процессы через `ProcessHandle`; `CommandExecutor` получил совместимый overload с token.
- `ToolRegistry` и `AgentTool` передают token конкретному инструменту. Для Maven и Git он доходит до process executor; для `delete_file` проверяется повторно после approval и до удаления.
- Отменённая задача переходит в `TaskState.CANCELLED`; `SessionMessageResult.Status.CANCELLED` позволяет frontend отобразить результат без сообщения об ошибке.
- `ApprovalHandler` получил cancellation-aware default overload: будущий Desktop UI adapter сможет закрывать активный диалог подтверждения при отмене.

### Автоматические проверки

В тестовый набор входят проверки `CancellationToken`, Agent, TaskBudget и TaskManager, отменяемых HTTP-вызовов Ollama/PolyStrata, завершения дерева процессов и отмены удаления файла во время ожидания approval. В частности, process-tree test запускает родительский Java-процесс и дочерний JVM и проверяет завершение обоих.

### Ограничения текущего интерфейса

- Текущий Console REPL синхронно ждёт завершения команды. Интерактивная команда `/cancel` не реализована, поскольку REPL не читает ввод во время синхронного выполнения задачи.
- Legacy `ConsoleApprovalHandler` блокирует поток на `Scanner`. При отмене во время такого prompt токен сразу получает сигнал, но сам prompt завершится только после ответа/закрытия ввода.
- Для пользовательских `ChatClient` и `CommandExecutor`, которые не переопределяют cancellation-aware overload, действует совместимый fallback: отмена проверяется до и после синхронной операции.
- Отмена файловой операции, которая уже завершилась до поступления сигнала, не откатывает изменения.
- CHAT остаётся отдельным conversational workflow и не управляется task cancellation API этого этапа.

Отсутствие интерактивной команды `/cancel` в синхронной консоли является известным ограничением текущего frontend, а не незавершённостью сквозного cancellation API. Полноценное интерактивное управление отменой относится к будущему Desktop UI.

---

## 4. Stage 5.5 — Structured Task Results & Partial Failure Diagnostics

**Статус: IN PROGRESS.** Подготовлена реализация и 13 новых тестов. Полный Maven suite на Java 25 пользователем ещё не запускался; этап не считается завершённым.

### Подготовленная реализация

- Добавлен immutable `TaskExecutionReport`, который хранит машинно-читаемые факты выполнения отдельно от текстового ответа модели.
- Отчёт различает фазы `WORKSPACE_RESEARCH` и `AGENT_EXECUTION`, фиксирует tool calls, outcome каждого вызова, успешные файловые операции, Maven validation results и `attentionItems`.
- Результат содержит отдельные причины завершения: `SUCCESS`, `PARTIAL_SUCCESS`, `PLAN_REJECTED`, `FAILED`, `ITERATION_LIMIT`, `CANCELLED`; `IN_PROGRESS` используется для незавершённого снимка.
- Для tool calls различаются `SUCCEEDED`, `FAILED`, `APPROVAL_REJECTED`, `CANCELLED` и `INTERRUPTED`.
- Maven report включает распознанный статус сборки, exit code и признак усечения вывода. Статус `BUILD FAILED` и timeout считаются ошибкой операции, даже если сама Maven-команда вернула текстовый результат штатно.
- Из результатов `create_file`, `write_file`, `apply_patch` и `delete_file` извлекаются тип изменения и относительный путь.
- `TaskManager` ведёт отдельный recorder для каждой активной задачи и сохраняет итоговый report в immutable `TaskSnapshot`, включая terminal failure/cancellation.
- `SessionMessageResult` предоставляет optional report для обычного завершения, отказа плана и отмены. `ApplicationMessageService.getTasksForSession` позволяет frontend получить снимки завершившихся задач, в том числе с ошибкой.
- Console показывает краткое summary при завершении задачи и при обработке terminal failure.
- Текущий текстовый ответ Agent остаётся в `TaskSnapshot.response()`; он не подменяется структурированным отчётом и не трактуется как проверенный факт.

### Данные и безопасность

- Raw tool arguments, file contents и полный Maven stdout в отчёт не записываются.
- Для search tools используется фиксированное описание операции без поискового запроса; для прочих операций сохраняется только краткая сводка.
- Диагностические строки ограничены по длине; распространённые форматы credential-полей и Bearer credentials маскируются. Это best-effort redaction, а не гарантия обнаружения любых секретов.
- Файловые изменения отражают успешные результаты соответствующих Harness tools. Они не заменяют фактический Git diff или независимую проверку workspace.
- `attentionItems` фиксирует неуспешные/отклонённые/отменённые/незавершённые операции, task failure и достижение лимита итераций. Harness намеренно не пытается превращать текстовую самооценку модели о «незавершённой работе» в подтверждённый факт; narrative остаётся доступен отдельно.
- Хранилище задач остаётся in-memory. Persistence не входит в Stage 5.5.

### Подготовленные тесты

Добавлено 13 тестов: unit cases для recorder (включая Maven failure, approval rejection, cancellation, iteration limit и отсутствие утечки аргументов/содержимого), TaskManager workflow test с реальным созданием файла и partial tool failure, а также Application Layer test, проверяющий доступность отчёта terminal failure через task snapshots.

Ожидаемое количество тестов после Stage 5.5: `313` (базовые 300 + 13 новых). Это расчётное значение, не результат Maven запуска.

### Проверки, которые должен выполнить пользователь

- `mvn clean compile test` на Java 25 / Windows.
- Проверить, что Console показывает changed files, tool outcomes, Maven status/exit code и attention items без дампа аргументов и полного вывода.
- Проверить, что failed task snapshot можно получить через `ApplicationMessageService.getTasksForSession`.

Stage 5.5 переводится в `DONE` только после успешного Maven suite и устранения обнаруженных регрессий.

---

## 5. Следующие этапы

| Область | Статус | Плановый этап |
|---|---|---|
| Структурированный итоговый отчёт и диагностика partial failure | IN PROGRESS — ожидается Maven-проверка | 5.5 |
| Integration tests полного workflow для success/rejection/failure/cancellation/approval | NOT STARTED | 5.6 |
| Gate готовности к самостоятельной разработке Harness | NOT PASSED | 6 |
| Persistent sessions / task storage | NOT STARTED | 7 |
| JavaFX 25 Desktop UI | NOT STARTED | 8 |
| Windows packaging через `jpackage` | NOT STARTED | 9 |
| Multi-workspace / multi-repository и YAML comparison/merge | PLANNED | 10 |

### Stage 5.6 — следующий шаг после проверки Stage 5.5

Добавить интеграционные тесты полного workflow для success, plan rejection, tool/build failure, approval rejection и cancellation. Проверять не только возвращаемые DTO, но и фактическое состояние workspace, Git diff/status, результат Maven и terminal state задачи. Stage 5.6 должен подтвердить согласованность structured report с побочными эффектами и реальным результатом операций.

---

## 6. Gate готовности к самостоятельной разработке локальной моделью

**Текущий статус: NOT PASSED.** Завершение Stage 5.1–5.4 является важным инфраструктурным checkpoint, но не означает, что Harness уже готов к автономному развитию. Stage 5.5 и 5.6 ещё требуют пользовательской проверки.

- [x] Базовые capabilities и ToolPolicy блокируют запрещённые категории на уровне dispatch.
- [x] Удаление и Maven требуют общего frontend-независимого `ApprovalHandler`.
- [x] AGENT запрашивает подтверждение плана перед запуском Agent.
- [x] PLAN исследует workspace read-only; базовый ручной сценарий выполнен.
- [x] AGENT ждёт подтверждения плана; ручные сценарии отказа и одобрения выполнены.
- [x] Ограничения размера контекста и tool outputs действуют для CHAT, Planner, Research и Agent.
- [x] Действуют общий лимит tool calls и защита от повторных одинаковых вызовов.
- [x] Сквозная отмена проверена автоматическими тестами для HTTP-запросов, process tree и approval race; полный suite прошёл на Java 25/Windows.
- [ ] Git diff/status и Maven compile/test доступны модели; полный вывод возвращается в цикл и виден пользователю в достаточном для ревью виде.
- [ ] Пользователь может просмотреть diff и структурированный итоговый отчёт перед принятием изменений.
- [ ] Есть достаточные integration tests на policy enforcement, path safety, dispatch, Agent loop, budgets, cancellation и approval flow.
- [ ] Проверен законченный end-to-end сценарий на отдельной тестовой задаче с проверенным stdout Maven.

Решение о прохождении Gate принимается после анализа актуальной ветки, тестов и практического прогона. Наличие отдельных компонентов не означает автоматического прохождения Gate.

---

## 7. История изменений

### 2026-12-15 — Stage 5.1: Context Control

- Введены character-based лимиты сериализованного `ChatRequest`, включая message history и tool definitions.
- `CHAT`, Planner, Workspace Research и Agent используют общий `ContextManager`.
- При превышении общего request budget Harness возвращает явную ошибку вместо молчаливого удаления сообщений.
- Tool results и диагностические arguments усекаются с явной отметкой.
- Пользователь сообщил `257 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS`.

### 2026-12-15 — Stage 5.2: Safe History Compaction

- Добавлен `ConversationCompactor` для Agent и CHAT.
- Agent сжимает только полностью завершённые tool-call циклы; исходная задача и план остаются защищёнными.
- CHAT использует summary + недавние сообщения только в запросе модели; полная история сессии сохраняется.
- Добавлены проверки недоверенного historical summary, маскирования распространённых credential patterns и суммаризации без tools.
- Пользователь сообщил `270 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS`.
- Изменения Stage 5.2 находятся в коммите `c66d47bd7fb7fa909f965c82d708b3abef823803`.

### 2026-12-16 — Stage 5.3: Task budgets and loop protection

- Добавлены общий task deadline, общий tool-call budget и защита от идентичных вызовов.
- Все фазы PLAN/AGENT используют общий `TaskBudget`; approval time не учитывается в active deadline.
- Пользователь сообщил `286 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` на Java 25.
- Изменения Stage 5.3 находятся в коммите `c225b696750528114d656508fe5d04462b83991a`.

### 2026-12-16 — Stage 5.4: Cancellation — завершено

- Добавлены `CancellationToken` и `TaskCancelledException`.
- Application Layer может запросить отмену активной PLAN/AGENT задачи по session id; отмена фиксируется как `CANCELLED`, а не `FAILED`.
- Токен передаётся через TaskBudget в Planner, Agent, историю-компактор и инструменты.
- Ollama/PolyStrata используют отменяемые HTTP futures; ProcessCommandExecutor завершает дерево дочерних процессов.
- Delete tool повторно проверяет отмену после пользовательского approval и до удаления файла.
- Добавлены автоматические тесты token, Agent, task manager, HTTP cancellation, process tree и delete approval race.
- Пользователь сообщил `300 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` на Java 25 / Windows.
- Реализация Stage 5.4 находится в коммите `6a9c9fde9579a614213bb34a16fe365a7d1e58d7`.

### 2026-12-16 — Stage 5.5: Structured Task Results — подготовлено, проверка ожидается

- Добавлен immutable `TaskExecutionReport` и task-scoped `TaskExecutionRecorder`.
- События Agent связываются с конкретной задачей и фазой research/execution.
- Фиксируются tool outcomes, file changes, Maven validation, approval rejection, partial failure, cancellation и iteration limit.
- Report сохраняется в `TaskSnapshot`; application layer и Console получают структурированные данные без raw tool arguments и полного Maven stdout.
- Добавлено 13 тестов. Требуется запуск полного Maven suite на Java 25 / Windows.

---

## 8. Правило подтверждения этапов

Этап переводится в `DONE` после того, как пользователь сообщил результат `mvn clean compile test` или эквивалентного полного Maven suite на Java 25 и выполнены предусмотренные для этапа проверки. Когда ручной сценарий не поддерживается текущим frontend (например, интерактивный `/cancel` в синхронном REPL), это ограничение явно документируется, а статус этапа определяется по согласованным API-критериям и автоматическим тестам. Статус Gate 6 оценивается отдельно и не выводится автоматически из завершения этапов 5.1–5.6.
