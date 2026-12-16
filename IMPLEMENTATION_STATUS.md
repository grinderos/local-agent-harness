# Local Agent Harness — журнал реализации

**Дата первичной фиксации:** 2026-12-13
**Последнее обновление:** 2026-12-16
**Рабочая ветка:** `feature/context-control`
**План разработки:** [`DEVELOPMENT_PLAN.md`](DEVELOPMENT_PLAN.md)
**Назначение:** фиксировать фактическое состояние проекта, результаты проверок и незакрытые ограничения.

> Статус `DONE` присваивается только после пользовательской проверки полного Maven suite и предусмотренных ручных сценариев. Изолированная проверка исходников не заменяет сборку проекта на Java 25.

---

## 1. Текущая базовая точка

| Параметр | Значение |
|---|---|
| Репозиторий | `grinderos/local-agent-harness` |
| Рабочая ветка | `feature/context-control` |
| HEAD для Stage 5.4 | `c225b696750528114d656508fe5d04462b83991a` |
| Родительский коммит | `c66d47bd7fb7fa909f965c82d708b3abef823803` |
| Версия проекта | `1.6.3` — не изменять в рамках Stage 5 |
| Java release | `25` |
| Build tool | Maven |
| JSON | Jackson `2.18.12` |
| Unit tests | JUnit Jupiter `5.10.2` |

GitHub использовался только для чтения. Изменения в удалённый репозиторий не отправлялись.

### Последние пользовательские результаты Maven

| Этап | Результат |
|---|---|
| Stage 4 | `245 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |
| Stage 5.1 | `257 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |
| Stage 5.2 | `270 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |
| Stage 5.3 | `286 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |

Результаты сообщены пользователем после запусков на Java 25.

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

### Stage 5.2 — подтверждённая реализация

- AGENT сохраняет исходную задачу и утверждённый план, сжимает только завершённые последовательности assistant tool call / tool results и не разрывает незавершённые цепочки.
- CHAT передаёт модели компактную историю, не изменяя полную историю `ChatSession`.
- Историческая суммаризация выполняется без доступных tools; вероятные секреты маскируются перед отправкой суммаризатору.
- Пользователь сообщил `270 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS`.

### Stage 5.3 — подтверждённая реализация

- Один `TaskBudget` используется для Workspace Research, Planner и Agent execution.
- Ограничены активное время задачи и общее количество tool calls; повторные идентичные вызовы ограничены по fingerprint имени инструмента и канонизированных аргументов.
- Повторные вызовы и превышение общего бюджета проверяются до dispatch; группа tool calls резервируется целиком.
- Время ожидания plan/delete/Maven approvals не расходует активный deadline.
- Исправлены независимость лимита одинаковых вызовов от общего лимита и тип ошибки malformed tool call.
- Пользователь подтвердил `286 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` на Java 25.

---

## 3. Stage 5.4 — Cancellation

**Статус: IN PROGRESS.** Подготовлена реализация; пользовательская Maven-проверка и ручной сценарий ещё не выполнены.

### Планируемая реализация

- `CancellationToken` обеспечивает потокобезопасный запрос отмены, проверку состояния и регистрацию callback-ов для разблокировки ресурсов.
- `TaskManager.cancelTask(sessionId)` запрашивает отмену активной PLAN/AGENT задачи. `ApplicationMessageService.cancelTask(sessionId)` предоставляет этот use case frontend-слою.
- Токен принадлежит одной задаче и передаётся через общий `TaskBudget` в Workspace Research, Planner и Agent.
- Отмена синхронного HTTP-запроса реализована через `HttpClient.sendAsync()` и cancellation callback, вызывающий `CompletableFuture.cancel(true)`, для Ollama и PolyStrata.
- Отмена Maven/Git процесса завершает процесс и обнаруженные дочерние процессы через `ProcessHandle`; `CommandExecutor` получил совместимый overload с token.
- `ToolRegistry` и `AgentTool` передают token конкретному инструменту. Для Maven и Git он доходит до process executor; для `delete_file` проверяется повторно после approval и до удаления.
- Отменённая задача переходит в `TaskState.CANCELLED`; `SessionMessageResult.Status.CANCELLED` позволяет frontend отобразить результат без сообщения об ошибке.
- `ApprovalHandler` получил cancellation-aware default overload: будущий JavaFX adapter может закрывать активный диалог подтверждения при отмене.

### Ограничения текущего этапа

- Текущий Console REPL синхронно ждёт завершения команды. Вызвать `ApplicationMessageService.cancelTask(sessionId)` можно из другого потока или будущего Desktop UI; интерактивная команда `/cancel` не добавляется, поскольку REPL не читает ввод во время синхронного выполнения задачи.
- Legacy ConsoleApprovalHandler блокирует поток на `Scanner`. При отмене во время такого prompt токен сразу получает сигнал, но сам prompt завершится только после ответа/закрытия ввода. Cancellation-aware overload позволяет будущему UI реализовать немедленное закрытие диалога.
- Для пользовательских `ChatClient` и `CommandExecutor`, которые не переопределяют cancellation-aware overload, действует совместимый fallback: отмена проверяется до и после синхронной операции. Реальные Ollama/PolyStrata и `ProcessCommandExecutor` поддерживают отмену выполняющейся операции.
- Отмена файловой операции, которая уже завершилась до поступления сигнала, не откатывает изменения. Перед разрушительными операциями token проверяется непосредственно перед их выполнением.
- CHAT остаётся отдельным conversational workflow и не управляется task cancellation API этого этапа.

Добавлено **14 тестов** (ожидаемый полный suite: `300 tests, 0 failures, 0 errors, 1 skipped`). Это ожидаемое количество, а не результат выполненного Maven запуска.

---

## 4. Следующие этапы

| Область | Статус | Плановый этап |
|---|---|---|
| Cancellation: Application Layer → Agent → HTTP → process tree | IN PROGRESS — текущий patch, ждёт проверки | 5.4 |
| Структурированный итоговый отчёт и диагностика partial failure | NOT STARTED | 5.5 |
| Integration tests полного workflow, включая failure/cancellation | NOT STARTED | 5.6 |
| Gate готовности к самостоятельной разработке Harness | NOT PASSED | 6 |
| Persistent sessions / task storage | NOT STARTED | 7 |
| JavaFX 25 Desktop UI | NOT STARTED | 8 |
| Windows packaging через `jpackage` | NOT STARTED | 9 |
| Multi-workspace / multi-repository и YAML comparison/merge | PLANNED | 10 |

---

## 5. Gate готовности к самостоятельной разработке локальной моделью

**Текущий статус: NOT PASSED.**

- [x] Базовые capabilities и ToolPolicy блокируют запрещённые категории на уровне dispatch.
- [x] Удаление и Maven требуют общего frontend-независимого `ApprovalHandler`.
- [x] AGENT запрашивает подтверждение плана перед запуском Agent.
- [x] PLAN исследует workspace read-only; базовый ручной сценарий выполнен.
- [x] AGENT ждёт подтверждения плана; ручные сценарии отказа и одобрения выполнены.
- [x] Ограничения размера контекста и tool outputs действуют для CHAT, Planner, Research и Agent.
- [x] Действуют общий лимит tool calls и защита от повторных одинаковых вызовов — пользователь сообщил 286 passing tests.
- [ ] Проверены отмена HTTP-запроса, завершение process tree и ручной сценарий cancellation на Java 25/Windows.
- [ ] Git diff/status и Maven compile/test доступны модели; полный вывод возвращается в цикл и виден пользователю.
- [ ] Пользователь может просмотреть diff и итоговый отчёт перед принятием изменений.
- [ ] Есть unit/integration tests на policy enforcement, path safety, dispatch, Agent loop, budgets, cancellation и approval flow.
- [ ] Проверен законченный end-to-end сценарий на отдельной тестовой задаче с проверенным stdout Maven.

Решение о прохождении Gate принимается после анализа актуальной ветки, тестов и практического прогона. Наличие отдельных компонентов не означает автоматического прохождения Gate.

---

## 6. История изменений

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

### 2026-12-16 — Stage 5.4: Cancellation (подготовка)

- Добавлены cancellation token и `TaskCancelledException`.
- Application Layer может запросить отмену активной PLAN/AGENT задачи по session id; отмена фиксируется как `CANCELLED`, а не `FAILED`.
- Токен передаётся через TaskBudget в Planner, Agent, историю-компактор и инструменты.
- Ollama/PolyStrata используют отменяемые HTTP futures; ProcessCommandExecutor завершает дерево дочерних процессов.
- Delete tool повторно проверяет отмену после пользовательского approval и до удаления файла.
- Добавлены тесты token, Agent, task manager, HTTP cancellation, process tree и delete approval race. Требуется полный `mvn clean test` на Java 25 и ручная Windows проверка.

---

## 7. Правило подтверждения этапов

Этап переводится в `DONE` после того, как пользователь сообщил результат `mvn clean test` на Java 25 и выполнил предусмотренные ручные сценарии. До этого изменения считаются подготовленными или находящимися в `IN PROGRESS`.
