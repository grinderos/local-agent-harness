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
| Default branch | `develop` |
| Рабочая ветка | `feature/console-frontend` |
| HEAD проверенной базы | `c96b338cefb4b16ac54265dac0aa2e0fd883db73` |
| HEAD `develop` на момент проверки | `16ea64eb56c846b89f7a600a757515a1dafa83d9` |
| Версия до Stage 4 | `1.5.2` |
| Версия в текущем наборе | `1.6.0` |
| Java release | `25` |
| Build tool | Maven |
| JSON | Jackson `2.18.12` |
| Unit tests | JUnit Jupiter `5.10.2` |

### Последний результат Maven, сообщённый пользователем

Проверка Stage 3B после исправления порядка сессий и test helper:

```text
Tests run: 225, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Это результат, сообщённый пользователем для ветки `feature/console-frontend`. Один тест пропускается из-за ограничения создания symbolic link в Windows-среде. Stage 4 в текущем наборе ещё не применён и Maven-проверку не проходил.

---

## 2. Реализовано и проверено пользователем

| Область | Реализация | Статус |
|---|---|---|
| База проекта | Java 25, Maven, Jackson, JUnit | DONE |
| API клиентов | `ChatClient`, Ollama и PolyStrata | DONE |
| Конфигурация | `AppConfig`, `ModelProvider`, `ModelSettings`; настройки из environment | DONE — базовый вариант |
| Создание клиентов | `ChatClientFactory`, `ChatClientProvider`; API key только через env reference | DONE |
| Tool Calling / Agent Loop | Tool DTO, Registry, loop с лимитом итераций | DONE — базовый вариант |
| Tool capabilities / ToolPolicy | CHAT / PLAN / AGENT; fail-closed классификация и проверки при dispatch | DONE — пользователь сообщил 184 passing tests |
| Workspace tools | list/read/search/create/write/patch/delete, Git status/diff, Maven | DONE — базовый вариант |
| Approval | Общий `ApprovalHandler`, Console adapter, подтверждение delete/Maven | DONE — пользователь сообщил 197 passing tests |
| Plan approval | Planner → approval → Agent только при одобрении | DONE — пользователь сообщил 202 passing tests |
| Сессии | `ChatSession`, `SessionRepository`, in-memory repository, `SessionService` | DONE — in-memory вариант |
| CHAT application workflow | `ChatService`, история user/assistant, события | DONE |
| Console REPL 3A | `/help`, `/new`, `/sessions`, `/use`, `/repo`, `/model`, `/exit`; CHAT | DONE — пользователь сообщил 211 passing tests и ручную проверку |
| Console Modes 3B | `/mode`, `/new [mode]`, маршрутизация CHAT / PLAN / AGENT, workspace-specific registry | DONE — пользователь сообщил 225 passing tests |
| Порядок сессий | Tie-break по последнему факту сохранения при равном `Instant` | DONE — включено в 225 passing tests |
| Provider selection в Console tests | Fake clients резолвятся по `ModelSettings` | DONE — включено в 225 passing tests |

---

## 3. Частично реализовано / требует дальнейшей работы

| Область | Текущее состояние | Что требуется |
|---|---|---|
| Этап 1 целиком | Конфигурация, сессии, CHAT application flow и Console REPL интегрированы | Сохранение сессий между перезапусками остаётся на этапе 7 |
| Workspace research | В текущем Stage 4 добавлен read-only исследовательский проход для PLAN и AGENT | Применить пакет и подтвердить Maven/ручным тестом; затем улучшать точность и контекст в рамках этапа 5 |
| TaskManager | В текущем Stage 4 добавлен синхронный coordinator с task state machine и event contract | Применить и проверить; cancellation и task budgets относятся к этапу 5 |
| Task history | В `TaskSnapshot` фиксируются запрос, research, план, approval, response/failure и timestamps; в ChatSession записывается итоговый отчёт | Полная история внутренних tool calls/Agent messages и persistent task storage ещё не реализованы |
| PLAN | Исследование использует только `ToolPolicy.PLAN`; для принятия research требуется успешный workspace read/search tool | Проверить на реальном workspace и нескольких запросах |
| AGENT | Research → plan → approval → execution; удаление и Maven имеют отдельные подтверждения | Отдельный post-execution verification state пока не реализован |
| Session immutability | Список `ChatSession.messages` копируется неглубоко | Глубокая неизменяемость вложенных DTO перед persistence |
| Debug output | Agent/Planner пишут диагностику напрямую в stdout | Разделить пользовательский вывод и структурированное логирование |

---

## 4. Следующие этапы

| Область | Статус | Плановый этап |
|---|---|---|
| Workspace read-only research loop | Подготовлен в текущем наборе; ожидает Maven-проверки | 4 |
| Передача research findings в Planner | Подготовлена; ожидает Maven-проверки | 4 |
| Task state machine и `TaskManager` | Подготовлены; ожидают Maven-проверки | 4 |
| Task state events и Console adapter | Подготовлены; ожидают Maven-проверки | 4 |
| Полная история внутренних Agent tool calls | NOT STARTED | 4–5 |
| Отдельное post-execution verification | NOT STARTED | 4–5 |
| Context manager / ограничение истории и tool outputs | NOT STARTED | 5 |
| Task budget, cancellation, повторные tool calls | NOT STARTED | 5 |
| End-to-end тесты полного AGENT workflow на тестовом workspace | PARTIAL — появились отдельные integration-like unit сценарии; нужен практический прогон | 5–6 |
| Gate готовности к самостоятельной разработке Harness | NOT PASSED | 6 |
| Persistent sessions / task storage | NOT STARTED | 7 |
| JavaFX 25 Desktop UI | NOT STARTED | 8 |
| `jpackage` Windows distribution | NOT STARTED | 9 |

**Этап 3 — DONE** по пользовательскому результату `225 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS`.  
**Этап 4 — PARTIAL**: текущий набор добавляет workspace research и TaskManager; статус можно повысить после применения, успешного Maven-прогона и ручной проверки на реальном workspace.

---

## 5. Gate готовности к самостоятельной разработке локальной моделью

**Текущий статус: NOT PASSED.**

- [x] Базовые capabilities и ToolPolicy блокируют запрещённые категории на уровне dispatch (184 теста, по сообщению пользователя).
- [x] Удаление и Maven требуют общего frontend-независимого `ApprovalHandler` (197 тестов, по сообщению пользователя).
- [x] AGENT запрашивает подтверждение плана перед запуском Agent (202 теста, по сообщению пользователя).
- [ ] PLAN выполняет read-only research и технически не меняет workspace — Stage 4 подготовлен, ожидает применения и практической проверки.
- [ ] AGENT workflow в реальном workspace проверен end-to-end.
- [ ] Git diff/status и Maven compile/test доступны модели, результаты возвращаются в цикл.
- [ ] Есть лимиты контекста, tool output, времени и операций на задачу.
- [ ] Долгие операции можно отменить.
- [ ] Пользователь может просмотреть diff и итоговый отчёт перед принятием изменений.

Решение о прохождении Gate принимается после анализа актуальной ветки, тестов и практического сценария. Наличие отдельных компонентов не означает автоматического прохождения Gate.

---

## 6. История изменений журнала

### 2026-12-14 — Application Layer, Tool Policy и Approval

- Добавлены конфигурация, сессии, Application Layer, capabilities и ToolPolicy.
- Введён общий `ApprovalHandler`; DeleteFileTool и MavenTool запрашивают подтверждение.
- Добавлен plan approval до запуска Agent.
- Пользователь сообщил 175, 184, 197 и 202 теста на соответствующих этапах; во всех указанных результатах 0 failures, 0 errors и один skipped.

### 2026-12-14 — Console Frontend 3A

- Добавлен REPL и управление сессиями, workspace, provider/model.
- CHAT работает через `ChatService`, история сохраняется в сессии.
- `Main` стал bootstrap для Console.
- Пользователь проверил команды/сессии/модель вручную и сообщил `211 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS`.
- Версия поднята пользователем до `1.5.0`; изменения объединены в `develop` через PR #9.

### 2026-12-14 — Console Modes 3B и hotfix

- Добавлены `/mode`, `/new [mode]`, `ApplicationMessageService`, PLAN и AGENT workflows, workspace-specific ToolRegistry.
- Исправлен детерминированный порядок сессий при равном `Instant`.
- Console test provider стал выбирать fake client по `ModelSettings`; approval test helper перестал дважды считать один request.
- Пользователь сообщил `225 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS`.
- Текущий проверенный HEAD ветки: `c96b338cefb4b16ac54265dac0aa2e0fd883db73`; версия до нового набора `1.5.2`.

### 2026-12-14 — Подготовлен Stage 4: Workspace Research и TaskManager

- `AgentRunResult` позволяет проверять, какие tools действительно были успешно dispatch-нуты.
- `WorkspaceResearchService` выполняет отдельный read-only проход с `ToolPolicy.PLAN` и требует хотя бы один успешный workspace read/search tool. Резюме ограничено 12 000 символами, включая маркер усечения.
- Workspace content и research summary передаются как недоверенные данные, не как инструкции; Planner и execution Agent получают явные anti-prompt-injection ограничения.
- `TaskPlanner` получает research summary и формирует план на основании наблюдений workspace.
- `TaskManager` реализует состояния `NEW`, `RESEARCHING`, `PLANNING`, `WAITING_APPROVAL`, `RUNNING`, `COMPLETED`, `PLAN_REJECTED`, `FAILED`; `CANCELLED` зарезервирован до реализации cancellation.
- Добавлены `TaskSnapshot`, `TaskRepository`, in-memory repository и `TaskStateChangedEvent`.
- После одобрения в Agent передаются исходная задача, research summary и план.
- История сессии фиксирует research, план, решение и результат/ошибку; Console выводит state events.
- Добавлено 13 тестов относительно базовых 225; ожидаемое количество suite — 238.
- Maven-проверка Stage 4 ожидает применения пользователем на Java 25.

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
