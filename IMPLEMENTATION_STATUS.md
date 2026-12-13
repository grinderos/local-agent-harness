# Local Agent Harness — журнал реализации

**Дата первичной фиксации:** 2026-12-13  
**План разработки:** [`DEVELOPMENT_PLAN.md`](DEVELOPMENT_PLAN.md)  
**Назначение:** фактическое состояние проекта, выполненные шаги, незакрытые ограничения и результаты проверок.

> Это рабочий журнал. Обновлять его после завершения каждого логического этапа. Статус `DONE` ставится только после проверки реализации и соответствующих тестов. Если тесты запускались пользователем, это явно отмечается как сообщённый результат, а не как независимо перепроверенный.

---

## 1. Текущая базовая точка

| Параметр | Значение |
|---|---|
| Репозиторий | `grinderos/local-agent-harness` |
| Проверенная ветка | `feature/agent-extending` |
| Проверенный HEAD | `ce51b5f33b4a81366ae9f107c1e2b6fb02e4180f` |
| Версия проекта в `pom.xml` | `1.4.1` |
| Java release | `25` |
| Build tool | Maven |
| JSON | Jackson `2.18.12` |
| Unit tests | JUnit Jupiter `5.10.2` |
| Текущий inference backend пользователя | PolyStrata, OpenAI-compatible endpoint |
| Workspace, использованный в раннем Main | `F:\AiProjects\java\order-service` (сейчас задан hardcoded; должен стать настраиваемым) |

### Результат последней сообщённой пользователем проверки

Пользователь сообщал результат Maven test run:

```text
Tests run: 144, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Это результат, сообщённый пользователем в переписке. В рамках подготовки этого журнала Maven повторно не запускался. Один тест пропускается из-за ограничения создания symlink в Windows-среде.

---

## 2. Реализовано

| Область | Реализация | Статус |
|---|---|---|
| База проекта | Java 25, Maven, Jackson, JUnit | DONE |
| API клиентов | Контракт `ChatClient`, реализации Ollama и PolyStrata | DONE |
| Tool Calling | DTO запросов/ответов, function/tool definitions и tool calls | DONE |
| Agent Loop | Многошаговый цикл запрос → tool calls → tool results → следующий запрос; лимит итераций | DONE |
| Tool Registry | Регистрация инструментов, проверка имён/дубликатов, dispatch | DONE — базовый вариант |
| Workspace | `WorkspacePathResolver`, работа с путями в пределах workspace | DONE — базовый вариант |
| Исследование проекта | List directory, read file, search files, search in files | DONE |
| Изменение проекта | Create file, write file, apply patch, delete file | DONE — базовый вариант |
| Удаление | Есть callback подтверждения удаления | DONE — пока привязан к Console в `Main` |
| Сборка | Maven Tool с разрешённым набором goals | DONE — базовый вариант |
| Git | Git Status и Git Diff tools | DONE |
| Планирование | `AgentPlan`, `TaskPlanner`, `submit_plan`, базовая валидация шагов | DONE — начальная реализация |
| Тесты | Тесты Agent, Planner и инструментов | DONE — по сообщённому результату Maven run |

---

## 3. Частично реализовано / требует переработки

| Область | Текущее состояние | Что требуется |
|---|---|---|
| RunMode | Есть `CHAT`, `AGENT`, `PLANNED_AGENT`, но режимы не управляют реальным flow в `Main` | Перейти к семантике `CHAT`, `PLAN`, `AGENT` и подключить её к Application Layer и Tool Policy |
| Main | Одноразовый запуск с hardcoded provider, workspace и пользовательским запросом | Оставить только wiring/launch; вынести сценарии в Application Layer и frontend |
| TaskPlanner | Отправляет модели только `submit_plan`; не исследует workspace | Добавить read-only research loop и строить план на фактическом коде |
| ToolRegistry | Проверяет наличие инструмента и выполняет dispatch | Добавить capabilities и policy enforcement при выдаче definitions и при исполнении вызова |
| Approval | Подтверждение удаления использует `Scanner`/консольную лямбду в `Main` | Ввести frontend-независимый `ApprovalHandler`; Console и JavaFX должны предоставить свои реализации |
| Agent history | История сообщений создаётся локально внутри `Agent.run()` и теряется после завершения вызова | Перенести управление историей в модель сессии/Application Layer |
| Debug output | Agent/Planner печатают запросы, tool definitions и другие детали прямо в stdout | Разделить структурированные логи/диагностику и пользовательский ответ; не печатать секреты |
| File tools | Базовые операции реализованы | Дополнить тестами безопасности, ограничениями размера/типов, политиками и сценариями ошибок по мере необходимости |

---

## 4. Не реализовано

| Область | Статус | Плановый этап |
|---|---|---|
| `AppConfig` и конфигурация provider/model/endpoint | NOT STARTED | 1 |
| `ChatClientFactory` | NOT STARTED | 1 |
| `ChatSession` и история сессий | NOT STARTED | 1 |
| `SessionRepository` + in-memory implementation | NOT STARTED | 1 |
| Application Layer / use cases | NOT STARTED | 1 |
| Application events/progress contract | NOT STARTED | 1 |
| Tool capabilities и `ToolPolicy` | NOT STARTED | 2 |
| Исполняемый запрет write/build operations в PLAN | NOT STARTED | 2 |
| Общий `ApprovalHandler` | NOT STARTED | 2 |
| Интерактивный `ConsoleApplication` / REPL | NOT STARTED | 3 |
| Команды `/help`, `/mode`, `/model`, `/repo`, `/new`, `/sessions`, `/use`, `/exit` | NOT STARTED | 3 |
| Многоходовый CHAT с историей сессии | NOT STARTED | 3 |
| Planner с read-only исследованием проекта | NOT STARTED | 4 |
| Task Manager и конечный автомат задачи | NOT STARTED | 4 |
| Утверждение плана до первой записи в AGENT | NOT STARTED | 4 |
| Context manager / ограничение истории и tool outputs | NOT STARTED | 5 |
| Контроль повторных вызовов, task budget и cancellation | NOT STARTED | 5 |
| End-to-end тесты полного AGENT workflow | NOT STARTED | 5–6 |
| Gate готовности к разработке Harness локальной моделью | NOT PASSED | 6 |
| Устойчивое сохранение сессий | NOT STARTED | 7 |
| JavaFX Desktop UI | NOT STARTED | 8 |
| `jpackage` Windows distribution | NOT STARTED | 9 |

---

## 5. Gate готовности к разработке локальной моделью

**Текущий статус: NOT PASSED.**

Переход разрешается после выполнения и проверки всех обязательных критериев из Этапа 6 в `DEVELOPMENT_PLAN.md`.

Короткая проверочная таблица:

- [ ] Read/search инструменты позволяют модели самостоятельно изучить workspace.
- [ ] Write/create/patch операции работают в безопасных пределах workspace.
- [ ] Tool policy блокирует недоступные операции на уровне dispatch.
- [ ] PLAN не может писать, удалять или запускать Maven.
- [ ] AGENT получает подтверждение плана до внесения изменений.
- [ ] Git diff/status и Maven compile/test доступны и их результаты возвращаются модели.
- [ ] Есть лимиты контекста, tool output, итераций и времени.
- [ ] Долгие операции можно отменить.
- [ ] Ошибки и тестовые результаты возвращаются модели для анализа.
- [ ] End-to-end сценарий успешно проверен на тестовом workspace.
- [ ] Пользователь может проверить изменённые файлы и diff до принятия результата.

Gate принимает ChatGPT после анализа актуальной ветки/коммитов и фактических результатов тестирования. До этого момента локальная модель может использоваться только для ограниченных экспериментов.

---

## 6. История изменений журнала

### 2026-12-13 — Первичная фиксация состояния

- Проверена ветка `feature/agent-extending`, HEAD `ce51b5f33b4a81366ae9f107c1e2b6fb02e4180f`.
- Подтверждены Java 25, Maven и версия проекта `1.4.1`.
- Зафиксировано наличие API clients, tool calling, Agent Loop, инструментов чтения/изменения файлов, Maven/Git tools и начального Planner.
- Зафиксировано, что `Main` остаётся одноразовым и содержит hardcoded workspace/provider/request.
- Зафиксировано, что `RunMode` существует, но не управляет исполнением.
- Зафиксировано, что Planner не имеет read-only project tools и поэтому пока не может строить план на основании фактического исследования workspace.
- Зафиксировано отсутствие Application Layer, session model/repository, интерактивного Console REPL и исполняемых Tool Policies.
- Добавлен целевой выбор Desktop UI: JavaFX 25 LTS + FXML + CSS; реализация отложена до этапа 8.
- Gate готовности к разработке Harness локальной моделью оставлен `NOT PASSED`.

---

## 7. Шаблон записи нового шага

Добавлять запись после завершения каждого логического этапа:

```text
### YYYY-MM-DD — Краткое название шага

- Изменения: ...
- Основные классы/файлы: ...
- Проверка: команда Maven и результат тестов.
- Ограничения/известные проблемы: ...
- Commit/branch: ...
- Статус соответствующего этапа: DONE / PARTIAL / BLOCKED.
```
