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
| База разработки | `develop` |
| Рабочая ветка | `feature/console-frontend` |
| HEAD базы | `16ea64eb56c846b89f7a600a757515a1dafa83d9` |
| HEAD с первоначальным Stage 3B | `7197ddc1b176c1424f85d5011a5c52a647c47cd6` |
| Версия до hotfix | `1.5.1` |
| Версия в hotfix | `1.5.2` |
| Java release | `25` |
| Build tool | Maven |
| JSON | Jackson `2.18.12` |
| Unit tests | JUnit Jupiter `5.10.2` |

### Последний результат Maven, сообщённый пользователем

После применения первоначального Stage 3B пользователь сообщил три падающие проверки:

- `ConsoleApplicationTest.shouldCreateNewSessionWithRequestedModeAndCopySettings`: ожидался `PLAN`, фактически первым в списке оказался `CHAT`.
- `ApplicationMessageServiceTest.shouldRouteAgentModeThroughPlanApprovalAndExecution`: ожидался один записанный approval request, тестовый helper записал два.
- `ApplicationMessageServiceTest.shouldPersistPlanButNeverStartAgentWhenApprovalIsRejected`: аналогичный двойной учёт approval request.

Полный итоговый summary Maven для этого прогона пользователь не сообщал. Исправления в этом hotfix подготовлены, Maven в среде подготовки не запускался.

---

## 2. Реализовано

| Область | Реализация | Статус |
|---|---|---|
| База проекта | Java 25, Maven, Jackson, JUnit | DONE |
| API клиентов | `ChatClient`, Ollama и PolyStrata | DONE |
| Конфигурация | `AppConfig`, `ModelProvider`, `ModelSettings` | DONE — базовый вариант |
| Создание клиентов | `ChatClientFactory`, `ChatClientProvider`; API key только через env reference | DONE |
| Tool Calling / Agent Loop | Tool DTO, Registry, loop с лимитом итераций | DONE — базовый вариант |
| Tool capabilities / ToolPolicy | CHAT / PLAN / AGENT; fail-closed классификация и dispatch checks | DONE — пользователь сообщил 184 passing tests |
| Workspace tools | list/read/search/create/write/patch/delete, Git status/diff, Maven | DONE — базовый вариант |
| Approval | Общий `ApprovalHandler`, Console adapter, подтверждение delete/Maven | DONE — пользователь сообщил 197 passing tests |
| Plan approval | Planner → approval → Agent только при одобрении | DONE — пользователь сообщил 202 passing tests |
| Сессии | `ChatSession`, `SessionRepository`, in-memory repository, `SessionService` | DONE — in-memory вариант |
| CHAT application workflow | `ChatService`, история user/assistant, события | DONE |
| Console REPL 3A | `/help`, `/new`, `/sessions`, `/use`, `/repo`, `/model`, `/exit`; CHAT | DONE — пользователь сообщил 211 passing tests и ручную проверку |
| Console mode routing 3B | `ApplicationMessageService`, PLAN и AGENT use cases, workspace-specific registry | Реализация подготовлена в ветке, требует успешной повторной проверки |

---

## 3. Исправления текущего hotfix

| Файл | Изменение | Назначение |
|---|---|---|
| `InMemorySessionRepository.java` | При `save` существующая запись удаляется и добавляется в конец; `findAll` возвращает обратный порядок | Детерминированный порядок последнего сохранения даже при одинаковом `Instant` |
| `InMemorySessionRepositoryTest.java` | Добавлена проверка одинаковых timestamps и перемещения записи после повторного save | Регрессионная проверка Windows clock-resolution edge case |
| `ConsoleApplicationTest.java` | Fake provider резолвит клиента через `ModelSettings`; добавлен тест выбора Ollama fake после `/model ollama` | Проверка реального контракта provider selection, а не постоянного возврата одного клиента |
| `ApplicationMessageServiceTest.java` | Approval request записывается один раз в общей recording-обёртке; decision handler не дублирует запись | Устранение двойного учёта в тестах, без изменения production approval flow |
| `pom.xml` | Версия `1.5.1` → `1.5.2` | Patch version для исправления Stage 3B |

### Причины сбоев

1. `PLAN` не терялся при создании сессии. Порядок `findAll()` зависел от `Instant`; при одинаковом времени стабильная сортировка сохраняла порядок вставки, поэтому старый CHAT мог оказаться первым. Теперь порядок основан на последнем сохранении snapshots.
2. В production `Main` используется `ChatClientFactory`, который принимает `ModelSettings` и создаёт клиент нужного provider. Ошибка находилась в тестовом helper (`settings -> chatClient`), игнорировавшем аргумент. Теперь fake clients выбираются по `ModelSettings`.
3. Два падения `approvalRequests.size()` были вызваны тестовым helper, который записывал request в список и затем вызывал вложенный handler, записывавший тот же объект повторно. Production callback исполнялся один раз.

---

## 4. Следующие этапы

| Область | Статус | Плановый этап |
|---|---|---|
| Повторная Maven-проверка Stage 3B + hotfix | Ожидается | 3B |
| Read-only исследование проекта в PLAN | NOT STARTED | 4 |
| Разделение planning research loop и execution loop | NOT STARTED | 4 |
| Task Manager и конечный автомат задачи | NOT STARTED | 4 |
| Управляемая task history / task context | NOT STARTED | 4–5 |
| Context manager / ограничение истории и tool outputs | NOT STARTED | 5 |
| Task budget, cancellation, повторные tool calls | NOT STARTED | 5 |
| End-to-end тесты полного AGENT workflow | PARTIAL — unit workflow одобрения реализован; интеграционный сценарий необходим | 5–6 |
| Gate готовности к самостоятельной разработке Harness | NOT PASSED | 6 |
| Persistent sessions | NOT STARTED | 7 |
| JavaFX 25 Desktop UI | NOT STARTED | 8 |
| `jpackage` Windows distribution | NOT STARTED | 9 |

**Этап 3B пока не закрыт.** Он будет принят после успешного `mvn clean test` на Java 25 и ручного smoke test трёх режимов. Этап 4 до этого не начинаем.

---

## 5. Gate готовности к разработке локальной моделью

**Текущий статус: NOT PASSED.**

- [ ] Модель умеет самостоятельно изучать структуру workspace и находить/читать код.
- [ ] Модель умеет безопасно создавать и изменять файлы.
- [x] Базовые capabilities и ToolPolicy блокируют запрещённые категории на уровне dispatch (184 теста, по сообщению пользователя).
- [x] Удаление и Maven требуют общего frontend-независимого ApprovalHandler (197 тестов, по сообщению пользователя).
- [x] AGENT запрашивает подтверждение плана перед запуском Agent (202 теста, по сообщению пользователя).
- [ ] PLAN выполняет read-only research и технически не меняет workspace.
- [ ] AGENT workflow в реальном workspace проверен end-to-end.
- [ ] Git diff/status и Maven compile/test доступны модели, результаты возвращаются в цикл.
- [ ] Есть лимиты контекста, tool output, времени и операций на задачу.
- [ ] Долгие операции можно отменить.
- [ ] Пользователь может просмотреть diff и итоговый отчёт перед принятием изменений.

Решение о прохождении Gate принимается после анализа актуальной ветки, тестов и практического сценария.

---

## 6. История изменений журнала

### 2026-12-14 — Application Layer и Tool Policy

- Добавлены конфигурация, сессии, Application Layer, capabilities и ToolPolicy.
- Пользователь сообщил 175, 184, 197 и 202 теста на соответствующих этапах; во всех указанных результатах 0 failures, 0 errors и один skipped.

### 2026-12-14 — Approval и подтверждение плана

- Добавлен общий `ApprovalHandler`; DeleteFileTool и MavenTool запрашивают подтверждение.
- Добавлен `AgentTaskService` с цепочкой Planner → approval → Agent.
- Пользователь сообщил 202 теста, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS.

### 2026-12-14 — Console Frontend 3A

- Добавлен REPL и управление сессиями, workspace, provider/model.
- CHAT работает через `ChatService`, история сохраняется в сессии.
- `Main` стал bootstrap для Console.
- Пользователь сообщил 211 тестов, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS; выполнил ручную проверку.
- Версия поднята пользователем до `1.5.0`; изменения объединены в `develop` через PR #9.

### 2026-12-14 — Console Modes 3B (первый прогон выявил проблемы)

- В ветке `feature/console-frontend` добавлены `ApplicationMessageService`, `SessionMessageResult`, `PlanTaskService`, `AgentTaskServiceFactory`, `WorkspaceToolRegistryFactory`, `/mode` и `/new [mode]`.
- Пользователь сообщил о трёх failing assertions: порядок получения новых сессий и двойной учёт approval requests в двух unit tests.
- Ошибки локализованы: неоднозначный tie-break при равном `Instant` и повторная запись одного approval request в тестовом helper.

### 2026-12-14 — Подготовлен Stage 3B hotfix (ожидает Maven-проверки)

- `InMemorySessionRepository` теперь ранжирует snapshots по последнему факту сохранения, включая равные timestamps.
- `ConsoleApplicationTest` выбирает FakeChatClient по `ModelSettings`, добавлен тест provider resolution после `/model ollama`.
- `ApplicationMessageServiceTest` использует одну recording-обёртку и больше не считает один approval request дважды.
- Версия в пакете: `1.5.2`; база: HEAD `7197ddc1b176c1424f85d5011a5c52a647c47cd6`.
- Добавлены два регрессионных теста. Ожидаемое количество suite — около 225 тестов; Maven-результат ещё не получен.

---

## 7. Шаблон записи нового шага

```text
### YYYY-MM-DD — Краткое название шага

- Изменения: ...
- Основные классы/файлы: ...
- Проверка: команда Maven и результат тестов.
- Ограничения/известные проблемы: ...
- Commit/branch: ...
- Статус этапа: DONE / PARTIAL / BLOCKED.
```
