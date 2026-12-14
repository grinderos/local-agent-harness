# Local Agent Harness — журнал реализации

**Дата первичной фиксации:** 2026-12-13  
**Последнее обновление:** 2026-12-14  
**План разработки:** [`DEVELOPMENT_PLAN.md`](DEVELOPMENT_PLAN.md)  
**Назначение:** фактическое состояние проекта, выполненные шаги, незакрытые ограничения и результаты проверок.

> Статус `DONE` ставится только после проверки реализации и соответствующих тестов. Результаты Maven, сообщённые пользователем, отмечаются отдельно от независимо выполненных проверок.

---

## 1. Текущая базовая точка

| Параметр | Значение |
|---|---|
| Репозиторий | `grinderos/local-agent-harness` |
| Проверенная ветка | `feature/application-layer` |
| HEAD, база текущего набора Console REPL 3A | `7cac4b2b264eca8da5077f615af34b06c4ec15a5` |
| Версия проекта в проверенной ветке | `1.4.6` |
| Версия в подготовленном наборе | `1.4.7` |
| Java release | `25` |
| Build tool | Maven |
| JSON | Jackson `2.18.12` |
| Unit tests | JUnit Jupiter `5.10.2` |

### Последний результат Maven, сообщённый пользователем

Проверка после применения Application workflow подтверждения плана на ветке `feature/application-layer`:

```text
Tests run: 202, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Это результат, сообщённый пользователем. Один тест пропускается из-за ограничения создания symbolic link в Windows-среде. Текущий набор Console REPL 3A подготовлен после этой проверки и ожидает применения и отдельного Maven-прогона.

---

## 2. Реализовано

| Область | Реализация | Статус |
|---|---|---|
| База проекта | Java 25, Maven, Jackson, JUnit | DONE |
| API клиентов | Контракт `ChatClient`, реализации Ollama и PolyStrata | DONE |
| Конфигурация | `AppConfig`, `ModelProvider`, `ModelSettings`; настройки из environment | DONE — базовый вариант |
| Создание клиентов | `ChatClientFactory`, `ChatClientProvider`; endpoint/model/timeouts и имя env-переменной ключа | DONE — базовый вариант |
| Tool Calling | DTO запросов/ответов, function/tool definitions и tool calls | DONE |
| Agent Loop | Многошаговый цикл запрос → tool calls → tool results → следующий запрос; лимит итераций | DONE — базовый вариант |
| Tool Registry | Регистрация инструментов и dispatch с проверкой policy | DONE — базовый вариант |
| Tool capabilities | Классификация инструментов: чтение, Git, запись, удаление, build | DONE |
| ToolPolicy | Политики CHAT / PLAN / AGENT; фильтрация definitions и проверка при dispatch | DONE — пользователь сообщил 184 passing tests |
| Workspace | `WorkspacePathResolver`, работа с путями в пределах workspace | DONE — базовый вариант |
| Исследование проекта | List directory, read file, search files, search in files | DONE |
| Изменение проекта | Create file, write file, apply patch, delete file | DONE — базовый вариант |
| Сборка | Maven Tool с разрешённым набором goals и подтверждением запуска | DONE — пользователь сообщил 197 passing tests |
| Git | Git Status и Git Diff tools | DONE |
| Планирование | `AgentPlan`, `TaskPlanner`, `submit_plan`, базовая валидация шагов | DONE — начальная реализация |
| Общий Approval Handler | `ApprovalRequest`, `ApprovalType`, `ApprovalHandler`, Console adapter | DONE — пользователь сообщил 197 passing tests |
| Подтверждение удаления | `DeleteFileTool` запрашивает подтверждение через общий port | DONE — пользователь сообщил 197 passing tests |
| Подтверждение плана | `AgentTaskService`: Planner → approval → Agent только при одобрении | DONE — пользователь сообщил 202 passing tests |
| Сессии | `ChatSession`, `SessionRepository`, `InMemorySessionRepository` | DONE — in-memory вариант |
| Application Layer | `SessionService`, `ChatService`, application events для CHAT | DONE — базовый вариант |

---

## 3. Частично реализовано / требует переработки

| Область | Текущее состояние | Что требуется |
|---|---|---|
| Этап 1 целиком | Конфигурация, сессии и основные use cases реализованы | Подключить все пользовательские workflows через Application Layer и завершить Console Frontend |
| Console Frontend | Подготовлен первый срез REPL: `/help`, `/new`, `/sessions`, `/use`, `/repo`, `/model`, `/exit`; CHAT через `ChatService` | Применить пакет и проверить; добавить mode-aware маршрутизацию PLAN/AGENT и команды `/mode` |
| Main | В текущем наборе превращён в bootstrap: config → repository → application services → console | Проверить запуск REPL и далее оставить только composition/wiring |
| RunMode | Есть `CHAT`, `PLAN`, `AGENT`; `ChatService` разрешает только `CHAT` | Подключить PLAN и AGENT через единый application message router |
| TaskPlanner | Отправляет модели только `submit_plan`; не исследует workspace | Добавить read-only research loop и строить план на фактическом коде |
| Agent workflow | План → одобрение → запуск Agent работает через `AgentTaskService`; Agent history ещё локальна для одной задачи | Добавить TaskManager, состояния задачи, события и сохранение результатов в сессию |
| Agent history | `ChatService` хранит историю CHAT в `ChatSession`; `Agent.run()` создаёт локальную историю одной задачи | Перенести долгую историю и состояние agent task в управляемую сессию |
| Model generation parameters | Endpoint, model и timeouts конфигурируются; параметры генерации PolyStrata пока зашиты в клиенте | Вынести поддерживаемые параметры в model profile и согласовать provider-specific настройки |
| Session immutability | Список `ChatSession.messages` копируется, но вложенные коллекции в `ChatMessage.toolCalls` и `FunctionCall.arguments` могут оставаться изменяемыми | Добавить глубокое копирование/неизменяемые DTO и тесты перед persistence |
| Debug output | Agent/Planner печатают диагностические сведения напрямую в stdout | Разделить пользовательский вывод и структурированное логирование; убрать подробный вывод запросов из штатного потока |

---

## 4. Не реализовано

| Область | Статус | Плановый этап |
|---|---|---|
| Mode-aware application message router для CHAT / PLAN / AGENT | NOT STARTED | 3 |
| Команда `/mode chat|plan|agent` | NOT STARTED | 3 |
| Интерактивный Console Frontend целиком | PARTIAL — текущий пакет реализует REPL и CHAT | 3 |
| Planner с read-only исследованием проекта | NOT STARTED | 4 |
| Разделение read-only planning loop и execution loop | NOT STARTED | 4 |
| Task Manager и конечный автомат задачи | NOT STARTED | 4 |
| Context manager / ограничение истории и tool outputs | NOT STARTED | 5 |
| Контроль повторных вызовов, task budget и cancellation | NOT STARTED | 5 |
| End-to-end тесты полного AGENT workflow | PARTIAL — unit workflow одобрения есть; сквозной сценарий ещё нужен | 5–6 |
| Gate готовности к разработке Harness локальной моделью | NOT PASSED | 6 |
| Устойчивое сохранение сессий | NOT STARTED | 7 |
| JavaFX 25 Desktop UI | NOT STARTED | 8 |
| `jpackage` Windows distribution | NOT STARTED | 9 |

**Этап 1 остаётся PARTIAL. Этап 2 — DONE по проверенным критериям capabilities, policy enforcement и approval. Этап 3 начат; текущая поставка — подэтап 3A.**

---

## 5. Gate готовности к разработке локальной моделью

**Текущий статус: NOT PASSED.**

- [ ] Модель умеет самостоятельно изучать структуру workspace, искать и читать необходимые файлы.
- [ ] Модель умеет создавать и изменять файлы безопасными инструментами.
- [x] Базовые capabilities и ToolPolicy блокируют запрещённые категории на уровне dispatch (пользователь сообщил 184 passing tests).
- [x] Удаление и запуск Maven требуют общего frontend-независимого approval port (пользователь сообщил 197 passing tests).
- [x] AGENT workflow запрашивает подтверждение плана до запуска Agent (пользователь сообщил 202 passing tests).
- [ ] PLAN гарантированно не меняет проект и не запускает сборку в интегрированном application workflow.
- [ ] Git diff/status и Maven compile/test доступны, результаты возвращаются модели.
- [ ] Есть лимиты контекста, tool output, итераций и времени на уровне задачи.
- [ ] Долгие операции можно отменить.
- [ ] Ошибки и тестовые результаты возвращаются модели для анализа.
- [ ] Есть end-to-end сценарий на отдельном тестовом workspace.
- [ ] Пользователь может проверить изменённые файлы и diff до принятия результата.

Gate принимает Архитектор после анализа актуальной ветки/коммитов и фактических результатов тестирования. До этого момента локальная модель используется для ограниченных экспериментов, а не как основной исполнитель разработки Harness.

---

## 6. История изменений журнала

### 2026-12-13 — Первичная фиксация состояния

- Зафиксирована базовая реализация Agent Core, инструментов, Planner и тестов.
- Выбран Desktop UI: JavaFX 25 + FXML + CSS; реализация отложена.

### 2026-12-14 — Application Layer и конфигурация

- Добавлены `AppConfig`, `ModelProvider`, `ModelSettings`, `ChatClientFactory`, `ChatClientProvider`.
- Добавлены `ChatSession`, `SessionRepository`, `InMemorySessionRepository`, `SessionService`.
- Добавлены `ChatService` и события `ChatStartedEvent`, `ChatCompletedEvent`, `ChatFailedEvent`.
- Пользователь сообщил результат Maven: 175 тестов, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS.
- Этап 1 остался PARTIAL: Console Frontend не был реализован.

### 2026-12-14 — Tool capabilities и политики

- Добавлены `ToolCapability`, `ToolPolicy`, `ToolPermissionDeniedException`.
- `ToolRegistry` фильтрует definitions и повторно проверяет capability при dispatch.
- Пользователь сообщил результат Maven: 184 теста, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS.

### 2026-12-14 — Общий Approval Handler и подтверждение операций

- Общий `ApprovalHandler`, структурированный `ApprovalRequest` и `ConsoleApprovalHandler` применены в ветке.
- `DeleteFileTool` и `MavenTool` используют общий port; Maven-конструктор без handler работает fail-closed.
- Console требует точные токены `DELETE` для удаления и `RUN` для Maven.
- Пользователь сообщил результат Maven: 197 тестов, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS.

### 2026-12-14 — Plan approval workflow

- Добавлены `AgentTaskService` и `AgentTaskResult` в `harness.application.task`.
- Workflow: `TaskPlanner.createPlan` → `ApprovalRequest.executePlan` → `ApprovalHandler` → `Agent.run(task, plan)` только при явном одобрении.
- При отклонении возвращается `PLAN_REJECTED`, Agent не вызывается; ошибки Planner/approval также не запускают Agent.
- `Main` использует Application service вместо прямого вызова Agent.
- Пользователь сообщил результат Maven: 202 теста, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS.
- Этап 2 отмечен DONE по текущим критериям; полноценный TaskManager остаётся в этапе 4.

### 2026-12-14 — Подготовлен Console Frontend 3A (ожидает применения и Maven-проверки)

- Добавлен REPL `ConsoleApplication` с командами `/help`, `/new`, `/sessions`, `/use`, `/repo`, `/model`, `/exit`.
- Обычные текстовые сообщения маршрутизируются через `ChatService`; user/assistant сообщения остаются в истории сессии.
- `/repo` принимает только существующую директорию; `/model` меняет provider/model без хранения значения API key.
- `Main` заменён на thin bootstrap: `AppConfig.load()` → `SessionService` → `ChatService` → Console Frontend.
- Подэтап 3A намеренно ограничен CHAT. Команды `/mode` и workflows PLAN/AGENT добавляются вместе с application router в следующем подэтапе, чтобы UI не создавал видимость работающих режимов.
- Добавлено 10 unit-тестов Console Frontend. Maven-проверка ожидает применения пакета в среде Java 25.

---

## 7. Шаблон записи нового шага

```text
### YYYY-MM-DD — Краткое название шага

- Изменения: ...
- Основные классы/файлы: ...
- Проверка: команда Maven и результат тестов.
- Ограничения/известные проблемы: ...
- Commit/branch: ...
- Статус соответствующего этапа: DONE / PARTIAL / BLOCKED.
```
