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
| Рабочая ветка следующего этапа | `feature/console-frontend` |
| HEAD обеих веток при проверке | `16ea64eb56c846b89f7a600a757515a1dafa83d9` |
| Последний merge | PR #9 — `feature/application-layer` → `develop` |
| Версия проекта в базовой ветке | `1.5.0` |
| Версия в текущем наборе | `1.5.1` |
| Java release | `25` |
| Build tool | Maven |
| JSON | Jackson `2.18.12` |
| Unit tests | JUnit Jupiter `5.10.2` |

### Последний результат Maven, сообщённый пользователем

Проверка Console Frontend 3A после применения в проект:

```text
Tests run: 211, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Один тест пропускается из-за ограничения создания symbolic link в Windows-среде. Результат сообщил пользователь; независимый Maven-прогон в рамках подготовки следующего набора не выполнялся.

---

## 2. Реализовано

| Область | Реализация | Статус |
|---|---|---|
| База проекта | Java 25, Maven, Jackson, JUnit | DONE |
| API клиентов | `ChatClient`, Ollama и PolyStrata | DONE |
| Конфигурация | `AppConfig`, `ModelProvider`, `ModelSettings` | DONE — базовый вариант |
| Создание клиентов | `ChatClientFactory`, `ChatClientProvider`; API key только через env reference | DONE |
| Tool Calling | DTO запросов/ответов, function/tool definitions, tool calls | DONE |
| Agent Loop | Многошаговый цикл с лимитом итераций | DONE — базовый вариант |
| Tool Registry | Регистрация, policy-aware definitions и dispatch | DONE |
| Tool capabilities / ToolPolicy | CHAT / PLAN / AGENT; fail-closed классификация и проверка при dispatch | DONE — пользователь сообщил 184 passing tests |
| Workspace | `WorkspacePathResolver` | DONE — базовый вариант |
| Исследование проекта | list/read/search tools | DONE |
| Изменение проекта | create/write/patch/delete tools | DONE — базовый вариант |
| Maven и Git | Разрешённые Maven goals, Git status/diff | DONE |
| Approval | Общий `ApprovalHandler`, Console adapter, подтверждение delete/Maven | DONE — пользователь сообщил 197 passing tests |
| Plan approval | `AgentTaskService`: Planner → approval → Agent только при одобрении | DONE — пользователь сообщил 202 passing tests |
| Сессии | `ChatSession`, `SessionRepository`, in-memory repository, `SessionService` | DONE — в пределах текущей сессии процесса |
| CHAT application workflow | `ChatService`, история user/assistant, события | DONE |
| Console REPL 3A | `/help`, `/new`, `/sessions`, `/use`, `/repo`, `/model`, `/exit`; CHAT | DONE — smoke test и 211 passing tests сообщены пользователем |
| Console composition | `Main` запускает REPL через Application Layer | DONE — базовый bootstrap |

---

## 3. Частично реализовано / требует переработки

| Область | Текущее состояние | Что требуется |
|---|---|---|
| Этап 1 целиком | Конфигурация, сессии, CHAT application flow и REPL интегрированы | Смену режима и остальные workflows подключить через Application Layer (текущий набор) |
| PLAN | План создаётся через `submit_plan`, без инструментов и side effects | Добавить read-only workspace research loop на этапе 4 |
| AGENT | План → подтверждение → Agent; история выполнения сохраняется только итоговым сообщением | TaskManager, состояния, события, контекст и подробная task history на этапе 4–5 |
| RunMode | Значения CHAT / PLAN / AGENT есть; полноценный router подготовлен в текущем наборе | Применить и проверить маршрутизацию |
| TaskPlanner | Создаёт структурированный план, не исследует workspace | Добавить read-only research до submit_plan |
| Agent history | `Agent.run()` хранит сообщения локально в пределах одного запуска | Управляемая task history / context manager |
| Model generation parameters | Endpoint/model/timeouts конфигурируются; generation params не вынесены | Provider-specific model profile |
| Session immutability | Список сообщений копируется неглубоко | Глубокая неизменяемость вложенных DTO перед persistence |
| Debug output | Agent/Planner пишут диагностику напрямую в stdout | Разделить пользовательский вывод и структурированное логирование |

---

## 4. Следующие этапы

| Область | Статус | Плановый этап |
|---|---|---|
| Mode-aware application message router | Подготовлен в текущем наборе; ожидает Maven-проверки | 3B |
| `/mode chat|plan|agent` и `/new [mode]` | Подготовлены в текущем наборе; ожидают Maven-проверки | 3B |
| Workspace-specific Agent factory | Подготовлена; Agent registry строится для workspace/model текущей сессии | 3B |
| Read-only исследование проекта в PLAN | NOT STARTED | 4 |
| Отделение planning research loop и execution loop | NOT STARTED | 4 |
| Task Manager и конечный автомат задачи | NOT STARTED | 4 |
| Сохранение плана, approval и итога Agent в сессии | Базовая фиксация сообщений подготовлена в текущем наборе | 3B / 4 |
| Context manager / ограничение истории и tool outputs | NOT STARTED | 5 |
| Task budget, cancellation, повторные tool calls | NOT STARTED | 5 |
| End-to-end тесты полного AGENT workflow | PARTIAL — unit workflow одобрения реализован; интеграционный сценарий необходим | 5–6 |
| Gate готовности к самостоятельной разработке Harness | NOT PASSED | 6 |
| Persistent sessions | NOT STARTED | 7 |
| JavaFX 25 Desktop UI | NOT STARTED | 8 |
| `jpackage` Windows distribution | NOT STARTED | 9 |

Этап 2 отмечен DONE по проверенным критериям. Этап 3A (чатовый REPL) пользователь применил, запустил и проверил. Этап 3B подготовлен в ветку `feature/console-frontend` и ожидает применения/проверки. Этап 1 остаётся PARTIAL до подключения mode-aware workflows и завершения прикладных сценариев.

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

Решение о прохождении Gate принимается после анализа актуальной ветки, тестов и практического сценария. Наличие отдельных компонентов не означает автоматического прохождения Gate.

---

## 6. История изменений журнала

### 2026-12-14 — Application Layer и конфигурация

- Добавлены `AppConfig`, `ModelProvider`, `ModelSettings`, `ChatClientFactory`, `ChatClientProvider`.
- Добавлены сессии, in-memory repository, `SessionService`, `ChatService` и CHAT events.
- Пользователь сообщил 175 тестов, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS.

### 2026-12-14 — Tool capabilities и политики

- Добавлены `ToolCapability`, `ToolPolicy`, `ToolPermissionDeniedException`.
- `ToolRegistry` фильтрует definitions и повторно проверяет capability при dispatch.
- Пользователь сообщил 184 теста, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS.

### 2026-12-14 — Approval и подтверждение плана

- Введён общий `ApprovalHandler`; DeleteFileTool и MavenTool запрашивают подтверждение.
- Добавлен `AgentTaskService` с цепочкой Planner → approval → Agent.
- Пользователь сообщил 197 и затем 202 теста, без failures/errors, один skipped.

### 2026-12-14 — Console Frontend 3A

- Добавлен REPL и управление сессиями, workspace, provider/model.
- CHAT работает через `ChatService`, история сохраняется в сессии.
- `Main` стал bootstrap для Console.
- Пользователь проверил несколько команд вручную и сообщил `211 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS`.
- Версия проекта поднята пользователем до `1.5.0`; изменения объединены в `develop` через PR #9.

### 2026-12-14 — Подготовлен mode-aware Console workflow 3B

- Добавлены `ApplicationMessageService` и `SessionMessageResult` для маршрутизации по RunMode; добавлены проверки маршрутизации CHAT/PLAN/AGENT и сборки registry.
- PLAN создаёт план без изменений; исследование workspace пока не выполняется и запланировано на этап 4.
- AGENT получает model settings и workspace конкретной сессии, затем запрашивает одобрение плана перед Agent execution.
- Добавлены `PlanTaskService`, `AgentTaskServiceFactory`, `WorkspaceToolRegistryFactory`.
- Добавлены `/mode <chat|plan|agent>` и `/new [mode]`.
- В истории сессии сохраняются запрос пользователя и итог PLAN/AGENT; внутренний Agent context остаётся локальным.
- База набора: `develop` / `feature/console-frontend`, HEAD `16ea64eb56c846b89f7a600a757515a1dafa83d9`, Java 25, version 1.5.0; набор поднимает версию до 1.5.1.
- Maven-результат нового набора ожидается от пользователя; ориентировочное число тестов — 223 (211 базовых + 12 добавленных/расширенных).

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
