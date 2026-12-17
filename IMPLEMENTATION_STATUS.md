# Local Agent Harness — журнал реализации

**Дата первичной фиксации:** 2026-12-13  
**Последнее обновление:** 2026-12-17  
**Рабочая ветка:** `feature/structured-task-results`  
**HEAD на момент начала Stage 5.6:** `31e032297fabea9de5a563111fd6bad0b1431ed5`  
**HEAD после завершения Stage 5.6:** `c44f857e8108bde077b1078978671c4bce4a6081`  
**Базовая ветка:** `develop` (`032d151c13e16edbb650fedf815010d59ba51156`)  
**План разработки:** [`DEVELOPMENT_PLAN.md`](DEVELOPMENT_PLAN.md)  
**Назначение:** фиксировать фактическое состояние проекта, результаты проверок и незакрытые ограничения.

> Статус `DONE` присваивается после пользовательского подтверждения полного Maven suite на Java 25 и предусмотренных для этапа проверок. Ограничения текущего интерфейса фиксируются отдельно и не должны скрываться за статусом этапа.

---

## 1. Текущая базовая точка

| Параметр | Значение |
|---|---|
| Репозиторий | `grinderos/local-agent-harness` |
| Рабочая ветка | `feature/structured-task-results` |
| HEAD на момент начала Stage 5.6 | `31e032297fabea9de5a563111fd6bad0b1431ed5` |
| HEAD после завершения Stage 5.6 | `c44f857e8108bde077b1078978671c4bce4a6081` |
| База ветки | `develop` (`032d151c13e16edbb650fedf815010d59ba51156`) |
| Версия проекта в актуальной ветке | `1.7.1` |
| Java release | `25` |
| Build tool | Maven |
| JSON | Jackson `2.18.12` |
| Unit tests | JUnit Jupiter `5.10.2` |

`feature/structured-task-results` основана на `develop` и содержит функциональные изменения Stage 5.5/5.6, а также документационные обновления журнала реализации. Ветка не отстаёт от `develop`. В актуальном `pom.xml` ветки стоит версия `1.7.1`; версия в рамках Stage 5.6 не менялась.

### Последние пользовательские результаты Maven

| Этап | Результат |
|---|---|
| Stage 4 | `245 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |
| Stage 5.1 | `257 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |
| Stage 5.2 | `270 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |
| Stage 5.3 | `286 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |
| Stage 5.4 | `300 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |
| Stage 5.5 | `313 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |
| Stage 5.6 | `320 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` |

Пользователь подтвердил полный Maven suite на Java 25 после Stage 5.6: `320 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS`.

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
| Stage 5.1 | `ContextManager`, serialized request budgets, tool-output/diagnostic truncation | DONE — 257 тестов |
| Stage 5.2 | Безопасное сжатие завершённых Agent tool cycles и отдельная компактная история для CHAT | DONE — 270 тестов |
| Stage 5.3 | Общий task budget, tool-call limits, повторные вызовы, пауза бюджета на approvals | DONE — 286 тестов |
| Stage 5.4 | Сквозная отмена задач: Application Layer, Agent, HTTP-клиенты и дерево процессов | DONE — 300 тестов |
| Stage 5.5 | Structured Task Results и диагностика partial failure | DONE — 313 тестов |
| Stage 5.6 | Integration tests полного task workflow и фактических side effects | DONE — 320 тестов |

### Stage 5.1 — Context budgets

- Введены character-based лимиты сериализованного `ChatRequest`, включая message history и tool definitions.
- `CHAT`, Planner, Workspace Research и Agent используют общий `ContextManager`.
- При превышении общего request budget Harness возвращает явную ошибку вместо молчаливого удаления сообщений.
- Tool results и диагностические arguments усекаются с явной отметкой.
- Пользователь сообщил `257 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS`.

### Stage 5.2 — Safe history compaction

- AGENT сжимает только полностью завершённые последовательности assistant tool call / tool results; исходная задача и план остаются защищёнными.
- CHAT использует summary и недавние сообщения только в запросе модели; полная история `ChatSession` не меняется.
- Историческая суммаризация выполняется без доступных tools; распространённые шаблоны секретов маскируются перед отправкой суммаризатору.
- Историческая сводка рассматривается как недоверенный контекст, а не как новая инструкция.
- Пользователь сообщил `270 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS`.

### Stage 5.3 — Task budgets and loop protection

- Один `TaskBudget` используется для Workspace Research, Planner и Agent execution.
- Ограничены активное время задачи и общее количество tool calls; повторные вызовы ограничены по fingerprint имени инструмента и канонизированных аргументов.
- Повторные вызовы и превышение общего бюджета проверяются до dispatch; группа tool calls резервируется целиком.
- Время ожидания plan/delete/Maven approvals не расходуется в active deadline.
- Пользователь подтвердил `286 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` на Java 25.

### Stage 5.4 — Cancellation

- `CancellationToken` передаётся через общий `TaskBudget` в Workspace Research, Planner и Agent.
- `TaskManager.cancelTask(sessionId)` и `ApplicationMessageService.cancelTask(sessionId)` предоставляют frontend-независимый API отмены.
- Ollama и PolyStrata используют отменяемые HTTP futures; `ProcessCommandExecutor` завершает процесс и обнаруженное дерево дочерних процессов.
- `delete_file` проверяет token повторно после approval и до удаления.
- Отмена фиксируется как `TaskState.CANCELLED` / `SessionMessageResult.Status.CANCELLED`, а не как обычный failure.
- Пользователь сообщил `300 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` на Java 25 / Windows.

Известные ограничения: текущий Console REPL синхронен и не принимает команду `/cancel` во время выполнения; legacy approval adapter блокируется на `Scanner`; пользовательские клиенты/исполнители без cancellation-aware overload используют совместимый fallback; уже завершённые файловые операции не откатываются. Полноценное интерактивное управление отменой относится к Desktop UI.

### Stage 5.5 — Structured Task Results & Partial Failure Diagnostics

**Статус: DONE.** Пользователь сообщил `313 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` на Java 25.

- Добавлен immutable `TaskExecutionReport`, который хранит проверяемые Harness факты отдельно от текстового ответа модели.
- Отчёт различает `WORKSPACE_RESEARCH` и `AGENT_EXECUTION`, фиксирует tool calls, outcome каждого вызова, успешные файловые операции, Maven validation results и `attentionItems`.
- Причины завершения: `SUCCESS`, `PARTIAL_SUCCESS`, `PLAN_REJECTED`, `FAILED`, `ITERATION_LIMIT`, `CANCELLED`; для незавершённых snapshots — `IN_PROGRESS`.
- Для tool calls различаются `SUCCEEDED`, `FAILED`, `APPROVAL_REJECTED`, `CANCELLED` и `INTERRUPTED`.
- Maven report включает распознанный статус сборки, exit code и признак усечения вывода. `BUILD FAILED` и timeout считаются ошибкой операции, даже если tool вернул результат штатно.
- В отчёт попадают тип и относительный путь успешных `create_file`, `write_file`, `apply_patch`, `delete_file`.
- `TaskManager` создаёт recorder для каждой задачи и сохраняет итоговый report в immutable `TaskSnapshot`, в том числе для terminal failure/cancellation.
- `SessionMessageResult` предоставляет optional report; `ApplicationMessageService.getTasksForSession` позволяет получить snapshots завершившихся задач, включая failure.
- Console показывает краткое summary: outcome, количество tool calls, изменённые файлы, validations и attention items. Сырые аргументы, содержимое файлов и полный Maven stdout в отчёт не записываются.
- Credential redaction best-effort: распространённые форматы secret assignments и Bearer credentials маскируются, но это не гарантия обнаружения любых секретов.
- Файловые изменения отражают успешные результаты Harness tools; они не заменяют независимый Git diff и проверку workspace.
- Persistence не вводится: task storage остаётся in-memory.

---

## 3. Stage 5.6 — Integration tests полного workflow

**Статус: DONE.** Пользователь подтвердил `320 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` на Java 25 / Windows после добавления 7 integration tests.

### Покрываемые сценарии

1. Успешная задача: реальная перезапись файла в temporary workspace, настоящий локальный Git repository, проверка `git status` и `git diff`, Maven result и итогового report.
2. Отказ от плана: Agent execution не стартует, workspace не меняется, terminal state и report имеют `PLAN_REJECTED`.
3. Частичный успех: один файловый tool меняет файл, следующий завершается ошибкой; side effect сохраняется, report отражает `PARTIAL_SUCCESS` и attention item.
4. Ошибка модели после успешного изменения файла: задача получает `FAILED`, но snapshot содержит report и уже выполненное изменение файла.
5. Отмена после завершённой файловой операции во время следующего model request: task становится `CANCELLED`, report сохраняет совершённое изменение; rollback не предполагается.
6. Отказ в Maven approval после одобрения плана: Maven процесс не запускается, validation получает `APPROVAL_REJECTED`, задача отражается как partial success.
7. Console rendering: полный Application Layer workflow выводит структурированное summary, changed files и Maven status без печати file contents и raw tool arguments.

### Границы тестовой среды

- Файловые операции и Git status/diff выполняются на реальном временном workspace; тест создаёт локальный Git repository и требует доступный `git` в PATH.
- Maven subprocess в integration test заменён детерминированным `CommandExecutor`, чтобы тест не запускал вложенную сборку проекта и не зависел от сети/локальной Maven-конфигурации. Проверяется обработка результата `BUILD SUCCESS` / exit code, а не сам Maven CLI.
- Ответы модели задаются последовательностью scripted `ChatClient`; внешние LLM/provider не вызываются.

### Результат проверки пользователя

- Пользователь выполнил `mvn clean compile test` на Java 25 / Windows и подтвердил: `320 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS`.
- Интеграционный тест использует настоящий Git во временном репозитории; успешный запуск suite также подтверждает доступность Git из `PATH` в тестовой среде.
- Maven subprocess внутри integration tests заменён детерминированным `CommandExecutor`. Поэтому проверена обработка результата Maven и формирование отчёта, но не реальный запуск Maven CLI как действия модели в end-to-end задаче. Это остаётся отдельной проверкой для Gate 6.

---

## 4. Следующие этапы

| Область | Статус | Плановый этап |
|---|---|---|
| Structured Task Results и partial failure diagnostics | DONE — 313 тестов | 5.5 |
| Integration tests полного workflow | DONE — 320 тестов | 5.6 |
| Gate готовности к самостоятельной разработке Harness | NOT PASSED | 6 |
| Persistent sessions / task storage | NOT STARTED | 7 |
| JavaFX 25 Desktop UI | NOT STARTED | 8 |
| Windows packaging через `jpackage` | NOT STARTED | 9 |
| Multi-workspace / multi-repository и YAML comparison/merge | PLANNED | 10 |

---

## 5. Gate готовности к самостоятельной разработке локальной моделью

**Текущий статус: NOT PASSED.** Stage 5.1–5.6 завершены и дают необходимую инфраструктурную основу, но не доказывают готовность Harness к самостоятельной разработке локальной моделью. Критерии Gate ниже остаются предметом отдельной проверки.

- [x] Базовые capabilities и ToolPolicy блокируют запрещённые категории на уровне dispatch.
- [x] Удаление и Maven требуют общего frontend-независимого `ApprovalHandler`.
- [x] AGENT запрашивает подтверждение плана перед запуском Agent.
- [x] PLAN исследует workspace read-only; базовый ручной сценарий выполнен.
- [x] AGENT ждёт подтверждения плана; ручные сценарии отказа и одобрения выполнены.
- [x] Ограничения размера контекста и tool outputs действуют для CHAT, Planner, Research и Agent.
- [x] Действуют общий лимит tool calls и защита от повторных одинаковых вызовов.
- [x] Сквозная отмена проверена автоматическими тестами для HTTP-запросов, process tree и approval race.
- [x] Структурированный отчёт доступен через Application Layer и выводится в Console.
- [ ] Git diff/status и Maven compile/test доступны модели; полный вывод возвращается в цикл и виден пользователю в достаточном для ревью виде.
- [ ] Пользователь может просмотреть diff и структурированный итоговый отчёт перед принятием изменений.
- [ ] Есть достаточные integration tests на policy enforcement, path safety, dispatch, Agent loop, budgets, cancellation и approval flow.
- [ ] Проверен законченный end-to-end сценарий на отдельной тестовой задаче с реальным stdout Maven.

Stage 5.6 добавил 7 integration tests полного workflow: успешное выполнение, отказ от плана, partial success, failure после side effect, cancellation, отказ в Maven approval и Console summary. Они используют реальный filesystem/Git, scripted ChatClient и подменённый Maven executor. Критерий практического end-to-end прогона с реальным Maven stdout остаётся невыполненным.

Решение о прохождении Gate принимается после анализа актуальной ветки, тестов и практического прогона. Наличие отдельных компонентов или успешный полный Maven suite не означает автоматического прохождения этапа.

---

## 6. Правило подтверждения этапов

Этап переводится в `DONE` после того, как пользователь сообщил результат `mvn clean compile test` или эквивалентного полного Maven suite на Java 25 и выполнены предусмотренные для этапа проверки. Если проверка требует внешней программы (например Git), её зависимость от PATH документируется. Статус Gate 6 оценивается отдельно и не выводится автоматически из завершения этапов 5.1–5.6.
