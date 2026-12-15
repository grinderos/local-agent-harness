# Local Agent Harness — журнал реализации

**Дата первичной фиксации:** 2026-12-13  
**Последнее обновление:** 2026-12-15  
**План разработки:** [`DEVELOPMENT_PLAN.md`](DEVELOPMENT_PLAN.md)  
**Назначение:** фактическое состояние проекта, выполненные шаги, незакрытые ограничения и результаты проверок.

> Статус `DONE` ставится только после проверки реализации и соответствующих тестов. Результаты Maven, сообщённые пользователем, отмечаются отдельно от независимо выполненных проверок.

---

## 1. Текущая базовая точка

| Параметр | Значение |
|---|---|
| Репозиторий | `grinderos/local-agent-harness` |
| Default branch | `develop` |
| Рабочая ветка | `feature/context-control` |
| Базовый HEAD для текущего шага | `bc5df0e770d8c702551bbb03b630b0ccf9bac9d7` |
| HEAD `develop` на момент последней проверки | `bc5df0e770d8c702551bbb03b630b0ccf9bac9d7` |
| Версия проекта | `1.6.0` — не изменять в рамках hotfix |
| Java release | `25` |
| Build tool | Maven |
| JSON | Jackson `2.18.12` |
| Unit tests | JUnit Jupiter `5.10.2` |

### Последний результат Maven, сообщённый пользователем

Пользователь подтвердил на последнем коммите `feature/console-frontend` перед merge в `develop`:

```text
Tests run: 245, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Один тест пропускается из-за ограничения создания symbolic link в Windows-среде. Результат относится к коду, включённому в `develop` commit `bc5df0e`.

### Ручная проверка Stage 4, сообщённая пользователем

На workspace `F:\AiProjects\java\order-service` выполнены следующие сценарии:

- **PLAN:** Harness исследовал `KafkaSenderServiceImpl`, построил план на основании чтения файлов; пользователь отметил отсутствие Git diff.
- **AGENT, отказ:** план по задаче об `EventSenderSchedulerImpl` был отклонён пользователем; задача перешла в `PLAN_REJECTED`, execution Agent не запускался.
- **AGENT, одобрение:** выполнена задача по добавлению логирования в `OrderServiceImpl`. В логе видно подтверждение плана, изменение только `OrderServiceImpl.java`, запросы на подтверждение Maven compile и focused test.
- Итоговое сообщение Agent сообщило `BUILD SUCCESS` для compile и 6 passing tests для `OrderControllerTest`. В приложенном trace нет полного stdout Maven-процессов, поэтому эти результаты зафиксированы именно как сообщение Agent, а не как независимо просмотренный build output.

Основной пользовательский workflow PLAN → approval/rejection → AGENT execution проверен вручную. Отдельная отмена Maven/delete и восстановление после ошибки ещё не проверялись.

---

## 2. Реализовано и проверено пользователем

| Область | Реализация | Статус |
|---|---|---|
| База проекта | Java 25, Maven, Jackson, JUnit | DONE |
| API клиентов | `ChatClient`, Ollama и PolyStrata | DONE |
| Конфигурация | `AppConfig`, `ModelProvider`, `ModelSettings`; настройки из environment | DONE — базовый вариант |
| Создание клиентов | `ChatClientFactory`, `ChatClientProvider`; API key только через env reference | DONE |
| Tool Calling / Agent Loop | Tool DTO, Registry, loop с лимитом итераций | DONE — обработка incomplete результата прошла 242 теста на Java 25 |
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
| Stage 4 автоматические тесты | Workspace research, Planner findings, TaskManager state machine, Agent completion и ApplyPatch line endings | DONE — пользователь сообщил 245 tests, 0 failures, 0 errors, 1 skipped |
| Stage 4 ручной workflow | PLAN research, AGENT reject/approve, apply_patch на реальном Windows workspace | DONE по сообщённым сценариям |

---

## 3. Частично реализовано / требует дальнейшей работы

| Область | Текущее состояние | Что требуется |
|---|---|---|
| Этап 1 целиком | Конфигурация, сессии, CHAT application flow и Console REPL интегрированы | Сохранение сессий между перезапусками остаётся на этапе 7 |
| Workspace research | Read-only исследовательский проход для PLAN и AGENT; автоматические и базовые ручные проверки пройдены | Улучшать точность и контекст в рамках этапа 5 |
| TaskManager | Синхронный coordinator с task state machine, events и query API истории задач | Cancellation и task budgets относятся к этапу 5 |
| Task history | В `TaskSnapshot` фиксируются запрос, research, план, approval, response/failure и timestamps; в ChatSession записывается итоговый отчёт | Полная история внутренних tool calls/Agent messages и persistent task storage ещё не реализованы |
| PLAN | Исследование использует только `ToolPolicy.PLAN`; для принятия research требуется успешный workspace read/search tool | Проверить несколько дополнительных типов workspace и ошибочные сценарии |
| AGENT | Research → plan → approval → execution; удаление и Maven имеют отдельные подтверждения | Отдельный post-execution verification state пока не реализован |
| Session immutability | Список `ChatSession.messages` копируется неглубоко | Глубокая неизменяемость вложенных DTO перед persistence |
| Agent trace | Core публикует структурированные события с кратким summary и полными аргументами/результатами; Console показывает компактные строки и не печатает исходные промпты/код | JavaFX UI сможет отображать детали в раскрываемой панели; persistent trace не реализован |
| Agent result | TaskManager считает достижение max iterations ошибкой задачи | Пользователь подтвердил 242 passing tests на Java 25 |

---

## 4. Следующие этапы

| Область | Статус | Плановый этап |
|---|---|---|
| Полная история внутренних Agent tool calls | PARTIAL — transient structured events; нет persistent history | 4–5 |
| Отдельное post-execution verification | NOT STARTED | 4–5 |
| Context manager / ограничение истории и tool outputs | IN PROGRESS — текущий patch добавляет char budgets и tool-result truncation; требуется Maven/ручная проверка | 5.1 |
| Task budget, cancellation, повторные tool calls | NOT STARTED | 5 |
| End-to-end тесты полного AGENT workflow на тестовом workspace | PARTIAL — есть unit сценарии и ручной прогон на внешнем Java workspace | 5–6 |
| Gate готовности к самостоятельной разработке Harness | NOT PASSED | 6 |
| Multi-workspace / multi-repository, file-set comparisons and YAML key merge | PLANNED — added to roadmap; no implementation | 10 |
| Persistent sessions / task storage | NOT STARTED | 7 |
| JavaFX 25 Desktop UI | NOT STARTED | 8 |
| `jpackage` Windows distribution | NOT STARTED | 9 |

**Этап 3 — DONE** по пользовательскому результату `225 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS`.  
**Этап 4 — DONE**: пользователь сообщил `245 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS`; ручной сценарий AGENT с `apply_patch`, Delete approval и Maven approval завершился успешно.  
**Этап 5 — IN PROGRESS**: шаг 5.1 добавляет character-based context limits; автоматические тесты нового шага и полный Maven suite ещё должны быть выполнены пользователем.

---

## 5. Gate готовности к самостоятельной разработке локальной моделью

**Текущий статус: NOT PASSED.**

- [x] Базовые capabilities и ToolPolicy блокируют запрещённые категории на уровне dispatch (184 теста, по сообщению пользователя).
- [x] Удаление и Maven требуют общего frontend-независимого `ApprovalHandler` (197 тестов, по сообщению пользователя).
- [x] AGENT запрашивает подтверждение плана перед запуском Agent (202 теста, по сообщению пользователя).
- [x] PLAN исследует workspace read-only; базовый ручной сценарий выполнен.
- [x] AGENT ждёт подтверждения плана; ручные сценарии отказа и одобрения выполнены.
- [ ] Git diff/status и Maven compile/test доступны модели, результаты возвращаются в цикл и видны пользователю без потери вывода.
- [ ] Есть лимиты контекста, tool output, времени и операций на задачу.
- [ ] Долгие операции можно отменить.
- [ ] Пользователь может просмотреть diff и итоговый отчёт перед принятием изменений.
- [x] Прохождение max iterations приводит к FAILED, а не к ложному COMPLETED — покрыто и прошло в suite из 245 тестов.
- [x] `apply_patch` сопоставляет LF/CRLF без потери исходного стиля строк — покрыто и прошло в suite из 245 тестов; ручная проверка подтверждена пользователем.
- [ ] Лимит размера контекста и tool outputs действует для CHAT, Planner, Research и Agent — текущий patch; ожидает Maven/Java 25 проверки.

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

### 2026-12-14 — Stage 4: Workspace Research и TaskManager

- `AgentRunResult` позволяет проверять, какие tools действительно были успешно dispatch-нуты.
- `WorkspaceResearchService` выполняет отдельный read-only проход с `ToolPolicy.PLAN` и требует хотя бы один успешный workspace read/search tool. Резюме ограничено 12 000 символами, включая маркер усечения.
- Workspace content и research summary передаются как недоверенные данные, не как инструкции; Planner и execution Agent получают явные anti-prompt-injection ограничения.
- `TaskPlanner` получает research summary и формирует план на основании наблюдений workspace.
- `TaskManager` реализует состояния `NEW`, `RESEARCHING`, `PLANNING`, `WAITING_APPROVAL`, `RUNNING`, `COMPLETED`, `PLAN_REJECTED`, `FAILED`; `CANCELLED` зарезервирован до реализации cancellation.
- Добавлены `TaskSnapshot`, `TaskRepository`, in-memory repository и `TaskStateChangedEvent`.
- После одобрения в Agent передаются исходная задача, research summary и план.
- История сессии фиксирует research, план, решение и результат/ошибку; Console выводит state events.
- Пользователь применил Stage 4 на Java 25 и сообщил `238 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS`.

### 2026-12-14 — Stage 4: ручное тестирование и review

- PLAN исследовал `KafkaSenderServiceImpl`; пользователь сообщил, что Git diff остался пустым.
- В AGENT пользователь отклонил план по `EventSenderSchedulerImpl`; переход в `PLAN_REJECTED` выполнен, execution не запускался.
- В AGENT пользователь одобрил план по логированию `OrderServiceImpl`; изменения в Git diff ограничились этим классом.
- В trace видны отдельные запросы `RUN` для Maven compile и focused test. Финальный ответ Agent сообщил `BUILD SUCCESS` и 6 passing tests, но stdout Maven-команд в приложенном trace не представлен.
- Текущий проверенный HEAD перед этим hotfix: `d9c52bd7ebcb94270e7b9418a45acd891976453d`; версия проекта `1.6.0`.

### 2026-12-14 — Hotfix: Agent completion и compact execution trace

- `AgentTaskServiceFactory` возвращает `AgentRunResult`, а `TaskManager` переводит задачу в `FAILED`, если цикл Agent достиг лимита итераций без финального ответа.
- Добавлен regression test, проверяющий, что такая задача не сохраняется как `COMPLETED`.
- Добавлены frontend-независимые `AgentExecutionEvent` и `AgentExecutionListener`; события содержат краткое summary и полные arguments/result для диагностики и будущего UI.
- Agent и TaskPlanner больше не печатают полные prompts/ChatRequest; Console больше не печатает определения всех tools и сырые arguments (в частности содержимое файлов). Выводит одну компактную строку на завершённый tool call; для Maven показывает краткий статус.
- Полные детали остаются в событии и не выводятся в Console по умолчанию. Временный подробный вывод можно включить JVM property `-Dharness.agent.trace.details=true`; будущий JavaFX UI сможет показывать эти поля по раскрытию без изменения Agent Core.
- Добавлены четыре теста; пользователь сообщил `242 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` на Java 25. Версия остаётся `1.6.0`.


### 2026-12-14 — Hotfix: ApplyPatchTool line-ending compatibility

- База: `feature/console-frontend` HEAD `2d60578c8e20d67b6a51a0ebed24b6c0e54d41eb`; версия `1.6.0`.
- `ApplyPatchTool` нормализует CRLF/LF/CR только для поиска, сохраняя карту смещений в оригинальном тексте; изменяется только найденный диапазон, остальной файл остаётся неизменным.
- Поиск уникальности выполняется после нормализации, поэтому повторяющиеся фрагменты с разными line endings не обходят защиту от неоднозначного patch.
- Новая замена получает стиль первого обнаруженного окончания строки исходного файла; для файлов без переводов строк используется `System.lineSeparator()`.
- Добавлены три регрессионных теста: LF patch → CRLF file, CRLF patch → LF file, неоднозначное совпадение в смешанном файле.
- Целевые 19 методов `ApplyPatchToolTest` прошли в локальном изолированном запуске на JDK 21 с JUnit/API-заглушками. Это не заменяет Maven/JUnit запуск в проекте.
- Ожидаемый полный suite: 245 тестов, 0 failures, 0 errors, 1 skipped. Требуется пользовательский `mvn clean test` на Java 25 и ручная проверка в Windows workspace.
- Версия остаётся `1.6.0`; GitHub не изменялся.

### 2026-12-15 — Stage 4 закрыт; начало Stage 5.1 Context Control

- `feature/console-frontend` объединена в `develop` через PR #10; новая рабочая ветка `feature/context-control` создана от merge commit `bc5df0e770d8c702551bbb03b630b0ccf9bac9d7`.
- Пользователь сообщил полный результат `245 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` на Java 25. Stage 4 помечен DONE.
- Текущий patch вводит character-based ограничения сериализованного `ChatRequest` (включая message history и tool definitions) и максимальный размер каждого tool result; `CHAT`, Planner, Workspace Research и Agent используют общий `ContextManager`.
- При превышении общего request budget Harness отклоняет запрос до вызова модели; не удаляет молча середину истории и не разрывает пары assistant tool call/tool result. Для CHAT пользовательское сообщение, превышающее budget, не сохраняется в сессии.
- Tool results и диагностические arguments обрезаются с явным маркером; сохраняются начало и конец вывода. Автоматическая compaction/summarization остаётся шагом 5.2.
- Добавлены 12 тестов. Ожидаемый suite после patch: 257 tests, 0 failures, 0 errors, 1 skipped; Maven на Java 25 ещё не выполнялся.
- В `DEVELOPMENT_PLAN.md` добавлен будущий multi-workspace/multi-repository сценарий, включая безопасное сравнение YAML key paths и approval-gated перенос только отсутствующих ключей. Это roadmap item, не часть текущего implementation.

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
