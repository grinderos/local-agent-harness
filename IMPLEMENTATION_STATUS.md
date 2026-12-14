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
| HEAD до набора Approval Handler | `72f933a827c1033bfd70f58e0a38fa78d02f5c5d` |
| Версия проекта в `pom.xml` | `1.4.4` |
| Java release | `25` |
| Build tool | Maven |
| JSON | Jackson `2.18.12` |
| Unit tests | JUnit Jupiter `5.10.2` |
| Текущий inference backend пользователя | PolyStrata, OpenAI-compatible endpoint |

### Последний результат Maven, сообщённый пользователем

Проверка после применения Tool capabilities / ToolPolicy на ветке `feature/application-layer`:

```text
Tests run: 184, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Это результат, сообщённый пользователем. Один тест пропускается из-за ограничения создания symbolic link в Windows-среде. Набор Approval Handler, приложенный к этому журналу, ещё требует переноса в проект и отдельного Maven-прогона.

---

## 2. Реализовано

| Область | Реализация | Статус |
|---|---|---|
| База проекта | Java 25, Maven, Jackson, JUnit | DONE |
| API клиентов | Контракт `ChatClient`, реализации Ollama и PolyStrata | DONE |
| Tool Calling | DTO запросов/ответов, function/tool definitions и tool calls | DONE |
| Agent Loop | Многошаговый цикл запрос → tool calls → tool results → следующий запрос; лимит итераций | DONE — базовый вариант |
| Tool Registry | Регистрация инструментов и dispatch с проверкой policy | DONE — базовый вариант |
| Tool capabilities | Классификация инструментов: чтение, Git, запись, удаление, build | DONE |
| ToolPolicy | Политики CHAT / PLAN / AGENT; фильтрация definitions и проверка при dispatch | DONE — проверено пользователем, 184 теста успешно |
| Workspace | `WorkspacePathResolver`, работа с путями в пределах workspace | DONE — базовый вариант |
| Исследование проекта | List directory, read file, search files, search in files | DONE |
| Изменение проекта | Create file, write file, apply patch, delete file | DONE — базовый вариант |
| Сборка | Maven Tool с разрешённым набором goals | DONE — базовый вариант; подтверждение запуска подготовлено в текущем наборе |
| Git | Git Status и Git Diff tools | DONE |
| Планирование | `AgentPlan`, `TaskPlanner`, `submit_plan`, базовая валидация шагов | DONE — начальная реализация |
| Конфигурация | `AppConfig`, `ModelProvider`, `ModelSettings`; настройки из environment | DONE — базовый вариант |
| Создание клиентов | `ChatClientFactory`, `ChatClientProvider`; endpoint/model/timeouts и имя env-переменной ключа | DONE — базовый вариант |
| Сессии | `ChatSession`, `SessionRepository`, `InMemorySessionRepository` | DONE — in-memory вариант |
| Application Layer | `SessionService`, `ChatService`, application events для CHAT | DONE — базовый вариант |

---

## 3. Частично реализовано / требует переработки

| Область | Текущее состояние | Что требуется |
|---|---|---|
| Этап 1 целиком | Конфигурация, сессии и основные use cases реализованы | Перевести `Main` на thin bootstrap и подключить frontend через Application Layer |
| RunMode | Есть `CHAT`, `PLAN`, `AGENT`; `ChatService` разрешает только `CHAT` | Подключить все пользовательские режимы к полноценным workflows |
| Approval | Подготовлен общий `ApprovalHandler`, структурированный `ApprovalRequest`, Console adapter; в этом наборе подключены удаление и Maven | Перенести набор, выполнить Maven-тесты; затем связать approval плана с TaskManager |
| Main | Одноразовый запуск с hardcoded provider/workspace/request; shared approval handler вынесет подтверждение из тела `Main` | Оставить только wiring/launch; запускать Console Frontend через Application Layer |
| Console Frontend | Не реализован | Создать REPL, команды управления режимом/моделью/workspace/сессиями |
| TaskPlanner | Отправляет модели только `submit_plan`; не исследует workspace | Добавить read-only research loop и строить план на фактическом коде |
| AGENT workflow | Есть Planner и Agent, но нет сквозного управления подтверждением плана | Согласовать plan → approval → execution через Task Manager; до этого AGENT write flow не считается полностью защищённым |
| Agent history | `ChatService` хранит историю CHAT в `ChatSession`; `Agent.run()` создаёт локальную историю одной задачи | Перенести долгую историю и состояние agent task в управляемую сессию |
| Model generation parameters | Endpoint, model и timeouts конфигурируются; параметры генерации PolyStrata пока зашиты в клиенте | Вынести поддерживаемые параметры в model profile и согласовать provider-specific настройки |
| Session immutability | Список `ChatSession.messages` копируется, но вложенные коллекции в `ChatMessage.toolCalls` и `FunctionCall.arguments` могут оставаться изменяемыми | Добавить глубокое копирование/неизменяемые DTO и тесты перед persistence |
| Debug output | Agent/Planner печатают диагностические сведения напрямую в stdout | Разделить пользовательский вывод и структурированное логирование; убрать подробный вывод запросов из штатного потока |

---

## 4. Не реализовано

| Область | Статус | Плановый этап |
|---|---|---|
| End-to-end подтверждение плана до первой записи в AGENT | NOT STARTED; `ApprovalType.EXECUTE_PLAN` подготовлен как тип, но workflow ещё не подключён | 2 / 4 |
| Интерактивный `ConsoleApplication` / REPL | NOT STARTED | 3 |
| Команды `/help`, `/mode`, `/model`, `/repo`, `/new`, `/sessions`, `/use`, `/exit` | NOT STARTED | 3 |
| Многоходовый CHAT через Console Frontend | Application service есть; frontend не подключён | 3 |
| Planner с read-only исследованием проекта | NOT STARTED | 4 |
| Task Manager и конечный автомат задачи | NOT STARTED | 4 |
| Context manager / ограничение истории и tool outputs | NOT STARTED | 5 |
| Контроль повторных вызовов, task budget и cancellation | NOT STARTED | 5 |
| End-to-end тесты полного AGENT workflow | NOT STARTED | 5–6 |
| Gate готовности к разработке Harness локальной моделью | NOT PASSED | 6 |
| Устойчивое сохранение сессий | NOT STARTED | 7 |
| JavaFX 25 Desktop UI | NOT STARTED | 8 |
| `jpackage` Windows distribution | NOT STARTED | 9 |

---

## 5. Gate готовности к разработке локальной моделью

**Текущий статус: NOT PASSED.**

- [ ] Модель умеет самостоятельно изучать структуру workspace, искать и читать необходимые файлы.
- [ ] Модель умеет создавать и изменять файлы безопасными инструментами.
- [x] Базовые capabilities и ToolPolicy блокируют запрещённые категории на уровне dispatch (пользователь сообщил 184 passing tests).
- [ ] PLAN гарантированно не меняет проект и не запускает сборку в интегрированном application workflow.
- [ ] AGENT показывает план и ждёт подтверждения перед изменениями.
- [ ] Git diff/status и Maven compile/test доступны, результаты возвращаются модели.
- [ ] Есть лимиты контекста, tool output, итераций и времени.
- [ ] Долгие операции можно отменить.
- [ ] Ошибки и тестовые результаты возвращаются модели для анализа.
- [ ] Есть end-to-end сценарий на отдельном тестовом workspace.
- [ ] Пользователь может проверить изменённые файлы и diff до принятия результата.

Gate принимает Архитектор после анализа актуальной ветки/коммитов и фактических результатов тестирования. До этого момента локальная модель может использоваться только для ограниченных экспериментов.

---

## 6. История изменений журнала

### 2026-12-13 — Первичная фиксация состояния

- Зафиксирована базовая реализация Agent Core, инструментов, Planner и тестов.
- Выбран Desktop UI: JavaFX 25 + FXML + CSS; реализация отложена.

### 2026-12-14 — Application Layer (`feature/application-layer`)

- Добавлены/проверены `AppConfig`, `ModelProvider`, `ModelSettings`, `ChatClientFactory`, `ChatClientProvider`.
- Добавлены/проверены `ChatSession`, `SessionRepository`, `InMemorySessionRepository`, `SessionService`.
- Добавлены/проверены `ChatService` и события `ChatStartedEvent`, `ChatCompletedEvent`, `ChatFailedEvent`.
- Пользователь сообщил результат `mvn clean test`: 175 тестов, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS.
- Этап 1 остаётся PARTIAL: `Main` пока не переведён на thin bootstrap и Console Frontend ещё не реализован.

### 2026-12-14 — Tool capabilities и политики

- Добавлены `ToolCapability`, `ToolPolicy`, `ToolPermissionDeniedException`.
- Инструменты классифицируются fail-closed по стабильному имени function; custom tools должны явно переопределять `capability()`.
- `ToolRegistry` фильтрует definitions и повторно проверяет capability при dispatch.
- `Agent` принимает `ToolPolicy`; старый конструктор сохраняет поведение AGENT для совместимости.
- Пользователь сообщил результат `mvn clean test`: 184 теста, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS.
- Базовые политики инструментов отмечены DONE; полноценная интеграция workflows по режимам ещё не завершена.

### 2026-12-14 — Подготовлен общий Approval Handler (ожидает применения и Maven-проверки)

- Добавлены контракты `ApprovalRequest`, `ApprovalType`, `ApprovalHandler`.
- Добавлен `ConsoleApprovalHandler` как Console adapter; точные токены подтверждения: `DELETE` для удаления и `RUN` для Maven.
- `DeleteFileTool` использует общий approval port; временный legacy adapter сохранён для совместимости старых вызовов.
- `MavenTool` запрашивает подтверждение до запуска процесса; при отсутствии handler действует fail-closed.
- `Main` использует один общий ConsoleApprovalHandler для удаления и Maven.
- Добавлены тесты структурированного запроса, Console adapter, подтверждения/отказа удаления и Maven.
- Набор подготовлен для локального применения; Maven-результат ещё не получен. Stage 2 остаётся PARTIAL, поскольку plan approval должен быть подключён через TaskManager.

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
