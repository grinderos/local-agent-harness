# Local Agent Harness — журнал реализации

**Дата первичной фиксации:** 2026-12-13  
**Последнее обновление:** 2026-12-16  
**Рабочая ветка:** `feature/request-cancelation`  
**Исходный HEAD ветки:** `6a9c9fde9579a614213bb34a16fe365a7d1e58d7`  
**Родительский коммит:** `c225b696750528114d656508fe5d04462b83991a`  
**План разработки:** [`DEVELOPMENT_PLAN.md`](DEVELOPMENT_PLAN.md)  
**Назначение:** фиксировать фактическое состояние проекта, результаты проверок и незакрытые ограничения.

> Статус `DONE` присваивается после пользовательского подтверждения полного Maven suite на Java 25 и предусмотренных для этапа проверок. Ограничения текущего интерфейса фиксируются отдельно и не должны скрываться за статусом этапа.

---

## 1. Текущая базовая точка

| Параметр | Значение |
|---|---|
| Репозиторий | `grinderos/local-agent-harness` |
| Рабочая ветка | `feature/request-cancelation` |
| HEAD исходной ветки | `6a9c9fde9579a614213bb34a16fe365a7d1e58d7` |
| Родительский коммит | `c225b696750528114d656508fe5d04462b83991a` |
| Версия проекта в подготовленном пакете | `1.7.0` |
| Java release | `25` |
| Build tool | Maven |
| JSON | Jackson `2.18.12` |
| Unit tests | JUnit Jupiter `5.10.2` |

Версия в исходном `pom.xml` ветки была `1.6.4`; в подготовленном пакете она повышена до `1.7.0` для следующей версии, которая будет включена в `develop`.

На момент подготовки пакета `feature/request-cancelation` опережает `develop` на 4 коммита и не отстаёт от него. HEAD `develop`: `bc5df0e770d8c702551bbb03b630b0ccf9bac9d7`. Это снимок состояния на момент подготовки, а не гарантия отсутствия последующих изменений.

Изменения из этого пакета не отправлялись в GitHub и не коммитились.

### Последние пользовательские результаты Maven

| Этап | Результат |
|---|---|
| Stage 4 | `245 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |
| Stage 5.1 | `257 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |
| Stage 5.2 | `270 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |
| Stage 5.3 | `286 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |
| Stage 5.4 | `300 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |

Результаты сообщены пользователем после запусков на Java 25. Для Stage 5.4 пользователь подтвердил полный Maven suite.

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

**Статус: DONE.** Пользователь сообщил результат полного `mvn clean compile test`: `300 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` на Java 25.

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

Пользователь подтвердил полный результат `300 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` на Java 25 / Windows.

### Ограничения текущего интерфейса

- Текущий Console REPL синхронно ждёт завершения команды. Вызвать `ApplicationMessageService.cancelTask(sessionId)` можно из другого потока или будущего Desktop UI; интерактивная команда `/cancel` не реализована, поскольку REPL не читает ввод во время синхронного выполнения задачи.
- Legacy `ConsoleApprovalHandler` блокирует поток на `Scanner`. При отмене во время такого prompt токен сразу получает сигнал, но сам prompt завершится только после ответа/закрытия ввода. Cancellation-aware overload позволяет будущему UI реализовать немедленное закрытие диалога.
- Для пользовательских `ChatClient` и `CommandExecutor`, которые не переопределяют cancellation-aware overload, действует совместимый fallback: отмена проверяется до и после синхронной операции. Реальные Ollama/PolyStrata и `ProcessCommandExecutor` поддерживают отмену выполняющейся операции.
- Отмена файловой операции, которая уже завершилась до поступления сигнала, не откатывает изменения. Перед разрушительными операциями token проверяется непосредственно перед их выполнением.
- CHAT остаётся отдельным conversational workflow и не управляется task cancellation API этого этапа.

Отсутствие интерактивной команды `/cancel` в синхронной консоли является известным ограничением текущего frontend, а не незавершённостью сквозного cancellation API. Проверка отмены через Application Layer, HTTP и process tree покрыта автоматическими тестами. Полноценное интерактивное управление отменой относится к будущему Desktop UI.

---

## 4. Следующие этапы

| Область | Статус | Плановый этап |
|---|---|---|
| Структурированный итоговый отчёт и диагностика partial failure | NOT STARTED | 5.5 |
| Integration tests полного workflow, включая failure/cancellation/approval | NOT STARTED | 5.6 |
| Gate готовности к самостоятельной разработке Harness | NOT PASSED | 6 |
| Persistent sessions / task storage | NOT STARTED | 7 |
| JavaFX 25 Desktop UI | NOT STARTED | 8 |
| Windows packaging через `jpackage` | NOT STARTED | 9 |
| Multi-workspace / multi-repository и YAML comparison/merge | PLANNED | 10 |

### Предлагаемый следующий шаг: Stage 5.5

Добавить структурированный итог задачи, сохранив текущий текстовый ответ Agent. Итог должен различать подтверждённые Harness факты и самоотчёт модели: выполненные tool calls, реальные результаты операций, изменённые файлы, ошибки, результаты Maven/валидаций, незавершённую работу и причину завершения (успех, частичный успех, отказ, ошибка или отмена). Не вводить на этом этапе persistence и не подменять итоговый narrative одним DTO.

После Stage 5.5 — Stage 5.6: интеграционные тесты полного workflow для success, rejection, failure, cancellation и approval, с проверкой реальных изменений workspace, Git diff и результатов команд.

---

## 5. Gate готовности к самостоятельной разработке локальной моделью

**Текущий статус: NOT PASSED.** Завершение Stage 5.1–5.4 является важным инфраструктурным checkpoint, но не означает, что Harness уже готов к автономному развитию.

- [x] Базовые capabilities и ToolPolicy блокируют запрещённые категории на уровне dispatch.
- [x] Удаление и Maven требуют общего frontend-независимого `ApprovalHandler`.
- [x] AGENT запрашивает подтверждение плана перед запуском Agent.
- [x] PLAN исследует workspace read-only; базовый ручной сценарий выполнен.
- [x] AGENT ждёт подтверждения плана; ручные сценарии отказа и одобрения выполнены.
- [x] Ограничения размера контекста и tool outputs действуют для CHAT, Planner, Research и Agent.
- [x] Действуют общий лимит tool calls и защита от повторных одинаковых вызовов.
- [x] Сквозная отмена проверена автоматическими тестами для HTTP-запросов, process tree и гонки отмены во время approval; полный suite прошёл на Java 25/Windows.
- [ ] Git diff/status и Maven compile/test доступны модели; полный вывод возвращается в цикл и виден пользователю в достаточном для ревью виде.
- [ ] Пользователь может просмотреть diff и структурированный итоговый отчёт перед принятием изменений.
- [ ] Есть достаточные integration tests на policy enforcement, path safety, dispatch, Agent loop, budgets, cancellation и approval flow.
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

### 2026-12-16 — Stage 5.4: Cancellation — завершено

- Добавлены `CancellationToken` и `TaskCancelledException`.
- Application Layer может запросить отмену активной PLAN/AGENT задачи по session id; отмена фиксируется как `CANCELLED`, а не `FAILED`.
- Токен передаётся через TaskBudget в Planner, Agent, историю-компактор и инструменты.
- Ollama/PolyStrata используют отменяемые HTTP futures; ProcessCommandExecutor завершает дерево дочерних процессов.
- Delete tool повторно проверяет отмену после пользовательского approval и до удаления файла.
- Добавлены автоматические тесты token, Agent, task manager, HTTP cancellation, process tree и delete approval race.
- Пользователь сообщил `300 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` на Java 25 / Windows.
- Реализация Stage 5.4 находится в коммите `6a9c9fde9579a614213bb34a16fe365a7d1e58d7`.

---

## 7. Правило подтверждения этапов

Этап переводится в `DONE` после того, как пользователь сообщил результат `mvn clean compile test` или эквивалентного полного Maven suite на Java 25 и выполнены предусмотренные для этапа ручные сценарии. Когда ручной сценарий не поддерживается текущим frontend (например, интерактивный `/cancel` в синхронном REPL), это ограничение явно документируется, а статус этапа определяется по согласованным API-критериям и автоматическим тестам. Статус Gate 6 оценивается отдельно и не выводится автоматически из завершения этапов 5.1–5.4.
