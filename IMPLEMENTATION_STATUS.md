# Local Agent Harness — журнал реализации

**Дата первичной фиксации:** 2026-12-13
**Последнее обновление:** 2026-12-15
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
| HEAD ветки на момент подготовки Stage 5.3 | `c66d47bd7fb7fa909f965c82d708b3abef823803` |
| Предыдущий коммит | `df8f85d7a3fdd96fe151d926db268377d7f2b14c` |
| Версия проекта | `1.6.0` — не изменять в Stage 5 |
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

Эти результаты сообщены пользователем после запусков на Java 25.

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

### Stage 5.2 — подтверждённая реализация

- AGENT сохраняет исходную задачу и утверждённый план, сжимает только завершённые последовательности assistant tool call / tool results и не разрывает незавершённые цепочки.
- CHAT передаёт модели компактную историю, не изменяя полную историю `ChatSession`.
- Историческая суммаризация выполняется без доступных tools; вероятные секреты маскируются перед отправкой суммаризатору.
- Локальные исправления тестов Stage 5.2 устранены; пользователь сообщил `270 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS`.

---

## 3. Stage 5.3 — Task budgets and loop protection

**Статус: IN PROGRESS.** Подготовлена реализация; пользовательская Maven-проверка ещё не выполнена.

Планируемые ограничения:

- Общий deadline для одной PLAN/AGENT задачи.
- Единый лимит tool calls на всё выполнение: workspace research, planning и execution используют один объект бюджета.
- Время ожидания любого запроса `ApprovalHandler` (утверждение плана, удаление файла, запуск Maven) не расходует deadline.
- Повторный идентичный tool call определяется по имени инструмента и канонизированным аргументам. Аргументы не сохраняются в диагностике: для сравнения используется SHA-256 fingerprint.
- Целая группа tool calls резервируется до dispatch. Если оставшегося бюджета недостаточно, ни один вызов из группы не выполняется.
- Deadline проверяется до/после синхронных обращений к модели и перед dispatch инструмента.

Настройки:

| Environment variable | Default | Назначение |
|---|---:|---|
| `HARNESS_MAX_TASK_DURATION_SECONDS` | `1800` | Максимальное активное время задачи |
| `HARNESS_MAX_TASK_TOOL_CALLS` | `100` | Максимум tool calls за задачу |
| `HARNESS_MAX_IDENTICAL_TOOL_CALLS` | `2` | Допустимое число одинаковых вызовов |

**Ограничение Stage 5.3:** deadline кооперативный. Уже выполняющийся HTTP-запрос или внешний процесс этим этапом принудительно не прерывается. Сквозная отмена запроса и дерева процессов относится к Stage 5.4.

Ожидаемое количество тестов после Stage 5.3: **286** (270 текущих + 16 новых). Это ожидаемое значение, не результат выполненного Maven запуска.

---

## 4. Следующие этапы

| Область | Статус | Плановый этап |
|---|---|---|
| Cancellation: Application Layer → Agent → HTTP → process tree | NOT STARTED | 5.4 |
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
- [ ] Git diff/status и Maven compile/test доступны модели; полный вывод возвращается в цикл и виден пользователю.
- [ ] Действуют и проверены лимиты итераций, времени, количества операций, tool output и общего контекста.
- [ ] Долгие операции можно отменить.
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

### 2026-12-15 — Stage 5.3: Task budgets and loop protection

- Подготовлены `TaskBudget`, `TaskBudgetSettings` и `TaskBudgetExceededException`.
- Бюджет создаётся на уровне TaskManager и передаётся через research, planning и execution.
- Добавлены общий лимит времени, лимит tool calls и защита от многократного выполнения идентичного вызова.
- Все ожидания пользовательского подтверждения декорируются `TaskBudgetApprovalHandler`; task clock гарантированно возобновляется и после ошибки approval UI.
- Полный набор Maven тестов и ручная проверка ожидают выполнения пользователем.

---

## 7. Правило подтверждения этапов

Этап переводится в `DONE` после того, как пользователь сообщил результат `mvn clean test` на Java 25 и выполнил предусмотренные ручные сценарии. До этого изменения считаются подготовленными или находящимися в `IN PROGRESS`.
