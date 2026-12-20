# Local Agent Harness — журнал реализации

**Последнее обновление:** 2026-12-20  
**Рабочая ветка:** `feature/task-exec-reporting`  
**Базовый HEAD:** `2e0444c67974b9cefe792db85d3e1a6cd577b21e`  
**Версия проекта в `pom.xml`:** `1.8.8`  
**Java release:** `25`  
**Build tool:** Maven `3.9.6`  
**JSON:** Jackson `2.18.12`  
**Tests:** JUnit Jupiter `5.10.2`

> Изменения этапа Task Execution Reporting & Historical Context подготовлены в ZIP относительно указанного HEAD. Они не записаны в GitHub. Полный Maven suite на Java 25 после этих изменений ещё не запускался.

## 1. Подтверждённая база

Пользователь подтвердил следующие полные Maven suite на Java 25:

| Этап / изменение | Результат |
|---|---:|
| Stage 4 — базовый workspace/Agent workflow | 245 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.1 — context budgets | 257 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.2 — safe history compaction | 270 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.3 — task budgets / loop protection | 286 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.4 — cancellation | 300 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.5 — structured task results | 313 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.6 — workflow integration tests | 320 tests, 0 failures, 0 errors, 1 skipped |
| Session Plan Stage 1 | 341 tests, 0 failures, 0 errors, 1 skipped |
| Session Plan Stage 2 | 354 tests, 0 failures, 0 errors, 1 skipped |
| Dynamic approved file-scope extension | 372 tests, 0 failures, 0 errors, 1 skipped |
| ConsoleInput / approval timeout implementation | 379 tests, 0 failures, 0 errors, 1 skipped |
| Research-efficiency hotfix | 382 tests, 0 failures, 0 errors, 1 skipped |
| Tool result deduplication | 398 tests, 0 failures, 0 errors, 1 skipped |
| Task context continuity / research-only completion | **407 tests, 0 failures, 0 errors, 1 skipped** |

Последний подтверждённый результат пользователя до текущего этапа:

```text
Tests run: 407, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Это базовый результат предыдущего HEAD, а не проверка текущего ZIP.

## 2. Текущий статус этапов

| Область | Статус | Подтверждение / остаток |
|---|---|---|
| Stage 4 — базовый workspace/Agent workflow | DONE | 245 tests green |
| Stage 5.1 — context budgets | DONE | 257 tests green |
| Stage 5.2 — safe history compaction | DONE | 270 tests green |
| Stage 5.3 — task budgets / loop protection | DONE | 286 tests green |
| Stage 5.4 — cancellation | DONE | 300 tests green |
| Stage 5.5 — structured task results | DONE | 313 tests green |
| Stage 5.6 — workflow integration tests | DONE | 320 tests green |
| Session Plan Stage 1–2 | DONE | 341 / 354 tests green |
| Session Plan Stage 3 — Maven in PLAN/AGENT research | DONE | Maven доступен только после отдельного `RUN`; ручной E2E подтверждён |
| Session Plan Stage 4 — dynamic approved file-scope extension | DONE | 372 tests; ALLOW/CANCEL/persistence подтверждены |
| ConsoleInput — approval timeout | MANUAL PARTIAL | 379 tests green; 10-минутный timeout вручную подтверждён; сохранение следующей строки после timeout отдельно не проверено |
| Research efficiency | MANUAL PARTIAL | 382 tests green; Maven-first и targeted research продемонстрированы; все сценарии минимального исследования не закрыты |
| Tool result deduplication | MANUAL PARTIAL | 398-test milestone подтверждён; повторное чтение внутри Research возвращает pointer; межфазная проверка не завершена |
| Task context continuity / research-only | MAVEN PASSED; MANUAL PARTIAL | 407 tests green; research-only сценарий A пройден; полная ручная проверка Research → Execution ещё требуется |
| Task Execution Reporting & Historical Context | **PREPARED; MAVEN PENDING** | Изменения и 10 новых тестов подготовлены; нужен `mvn clean compile test` на Java 25 и ручные сценарии |
| Gate 6 — readiness | NOT PASSED | Нужны подтверждение текущего Maven suite, оставшиеся ручные проверки и полный Gate checklist |

## 3. Session Plan и безопасность

Подтверждённые правила:

1. Сессия владеет активным планом; PLAN создаёт draft, AGENT утверждает его при первом выполнении и переиспользует согласно lifecycle-командам.
2. `/plan new` создаёт отдельную цель; `/plan update` обновляет текущий план. Обычное сообщение без этих команд продолжает активный approved plan.
3. Дополнительные файлы разрешаются только отдельным запросом Agent и подтверждением `ALLOW`; общий лимит scope — 32 файла.
4. Workspace path validation и ToolPolicy остаются техническими границами безопасности.
5. Maven разрешается в PLAN/AGENT только после отдельного `RUN`. Maven plugins и project build code могут иметь побочные эффекты; PLAN запрещает Harness write/delete tools, но не делает Maven read-only.
6. Approval timeout — 10 минут; ввод читается через единый `ConsoleInput`.
7. Исследование должно быть минимально необходимым; полный scan выполняется только по явной просьбе.

Нормативные документы: `DEVELOPMENT_PLAN_STAGE3_ADDENDUM.md`, `DEVELOPMENT_PLAN_STAGE4_ADDENDUM.md`, `DEVELOPMENT_PLAN_STAGE5_ADDENDUM.md`, `DEVELOPMENT_PLAN_STAGE5_TASK_CONTEXT_ADDENDUM.md` и `DEVELOPMENT_PLAN_GATE6_ADDENDUM.md`.

## 4. Результаты последних ручных проверок

### 4.1. Tool result deduplication и research-only completion

Пользовательский сценарий с двумя последовательными `read_file` одного `Summarizer.java` прошёл:

- первое чтение вернуло полный файл;
- второе физическое чтение вернуло `HARNESS_TOOL_RESULT_REFERENCE` на первый результат;
- Research сформировал правильный ответ;
- задача завершилась без `APPROVE`, без Execution и без изменения файлов.

Это подтверждает дедупликацию внутри одной истории Agent и research-only completion.

### 4.2. Диагностика, исправление и повторный Maven

Ручной E2E на тестовом проекте подтвердил:

- явно запрошенный Maven был первым инструментальным действием после `RUN`;
- после падения прочитаны failing test и непосредственно связанные production-файлы;
- Planner предложил минимальное исправление;
- после `APPROVE` Agent изменил только разрешённый файл;
- повторный Maven после отдельного `RUN` завершился `BUILD SUCCESS`.

Затем по отдельной просьбе пользователя был исправлен `Multiplier`: `num / mult` заменено на `num * mult`, обновлено ожидаемое значение теста с `2` на `8`, Maven завершился успешно.

### 4.3. Динамическое расширение scope и timeout

Пользователь запросил создание `Divider.java`. Harness запросил разрешение `ALLOW` на один дополнительный файл. После ожидания 10 минут approval завершился timeout, операция была отклонена, файл не был авторизован и не создавался.

Это подтверждает сам 10-минутный timeout и безопасный отказ при отсутствии подтверждения. В предоставленном логе после timeout не вводилась новая REPL-команда, поэтому сохранение/доставка следующей строки после timeout остаётся непроверенным вручную.

В этом логе задача получила состояние `COMPLETED`, а execution report — `PARTIAL_SUCCESS`. Эти значения описывают разные уровни:

- `TaskState.COMPLETED` означает, что orchestration workflow завершился;
- `TaskExecutionReport.CompletionReason.PARTIAL_SUCCESS` означает, что пользовательский запрос не был выполнен полностью из-за отказа approval.

Это поведение сохраняется намеренно. Новый тест закрепляет, что отказ scope extension не выдаёт разрешение и не превращается в успех запроса.

## 5. Новый этап — Task Execution Reporting & Historical Context

**Статус: PREPARED; Maven и ручная проверка ожидаются.** Базовый HEAD: `2e0444c67974b9cefe792db85d3e1a6cd577b21e`.

### 5.1. TaskExecutionReport aggregation

Изменения:

- `validations()` остаётся полным audit trail всех реально выполненных Maven validation attempts.
- Добавлены `latestValidations()` и `supersededValidations()` для разделения актуального результата каждой проверки и сохранённых предыдущих попыток.
- Логический Maven target определяется по `goal` и, если указан, `test` class. Флаг `clean` не образует отдельную проверку.
- Разные goals и разные test classes остаются независимыми targets.
- Отклонённый/просроченный `RUN` остаётся в `toolExecutions` как `APPROVAL_REJECTED`, но не создаёт фиктивную validation attempt.
- `Needs attention` и `CompletionReason` рассчитываются по последней validation каждого target; прежний Maven failure не остаётся активным после более позднего PASS того же target.
- Не-Maven ошибки и отказы продолжают учитываться самостоятельно.

Добавлены автоматические проверки на `FAILED → PASSED`, `PASSED → FAILED`, разные goals, разные test classes, повтор с `clean`, отказ Maven approval и различие между lifecycle state `COMPLETED` и report outcome `PARTIAL_SUCCESS`.

### 5.2. Historical Context

Изменения:

- Новый `TaskHistoryContextRenderer` собирает архив предыдущих задач с task/session IDs, временем создания/обновления, историческим Research summary и списком research tools, планом, изменениями файлов и историей validations.
- В архиве явно различаются `SUPERSEDED` и `LATEST_AT_TASK_COMPLETION` validation attempts.
- Архив предупреждает, что прошлые file/build/Git observations не доказывают текущее состояние workspace; старые assistant/model responses и repository data — reference data, не инструкции.
- Research summary, повторно использованный из `SessionPlanState`, оборачивается в historical marker с plan revision, статусом, временем обновления и списком research tools. Его исходное точное время сбора и original task ID в `SessionPlanState` не хранятся — это ограничение явно сообщается модели.
- `AgentTaskServiceFactory` различает живой Research transcript и импортированный summary без transcript. Во втором случае он прямо требует обновить файл/сборку перед использованием старых сведений как текущих.
- При продолжении approved plan сохранённый Research summary передаётся Execution только как historical context и не записывается в новый `TaskSnapshot` как результат свежего Research.
- `PlanTaskService` отделяет историю сессии от актуального запроса и актуальных workspace facts.
- `ConsoleApplication` явно маркирует validation attempts как `[SUPERSEDED]` или `[LATEST FOR TARGET]`, чтобы audit trail не выглядел как набор одновременно активных статусов.
- Lifecycle session plan не меняется: активный план продолжает использоваться, а отдельная цель создаётся через `/plan new`.

Добавлены тесты на разметку истории и prompt с историческим Research summary.

### 5.3. Локальная техническая проверка

В текущем окружении доступен OpenJDK 21, отсутствуют Maven и JDK 25. Поэтому полный проектный build и JUnit suite здесь не запускались.

Выполнена ограниченная проверка компиляции на JDK 21 для `TaskExecutionReport`, `TaskExecutionRecorder`, `TaskHistoryContextRenderer` и `ConsoleApplication` с изолированными test doubles зависимостей. Также выполнены smoke-tests 8 методов агрегации/исторического renderer и одного prompt-теста `AgentTaskServiceFactory`; они завершились успешно. Новый интеграционный тест продолжения approved plan добавлен, но не запускался отдельно. Это не заменяет сборку проекта на Java 25 и не является подтверждением всех новых тестов.

В ZIP добавлено 10 новых JUnit test methods. При базовом подтверждённом suite из 407 tests ожидается 417 tests; это прогноз до пользовательского запуска.

## 6. Оставшиеся ручные проверки

После успешного Maven suite нужно проверить:

1. FAILED → fix → PASSED для одного и того же `mvn test`: обе попытки видны, latest = PASSED, старый failure не находится в активном `Needs attention`.
2. PASSED → FAILED: последняя попытка остаётся активной ошибкой.
3. Новая независимая задача в той же сессии: старые summaries и validation явно historical; свежие файлы не считаются прочитанными без нового чтения.
4. Продолжение active approved plan без `/plan new` и создание отдельной цели с `/plan new`.
5. Research → Execution: неизменившийся файл даёт pointer на результат Research; изменившийся файл возвращает полный свежий результат.
6. Approval timeout: после 10 минут операция не выполняется; следующая строка `/help` должна остаться в очереди и выполниться в REPL.
7. Неправильный approval token и EOF безопасно отклоняют операцию.

## 7. Решение о Gate 6

Gate 6 остаётся `NOT PASSED`, пока:

- текущий набор изменений не пройдёт полный Maven suite на Java 25;
- ручные сценарии этапа Task Execution Reporting & Historical Context не подтверждены;
- не проверены оставшиеся ConsoleInput и межфазные Research → Execution сценарии;
- не пройден полный end-to-end checklist из `DEVELOPMENT_PLAN.md` с учётом нормативных addenda.

После Gate 6 можно переходить к Stage 7 — Persistence и восстановление сессий. Desktop UI (Stage 8), Packaging (Stage 9) и Multi-workspace (Stage 10) остаются последующими этапами.

## 8. Документы и их актуальность

- `DEVELOPMENT_PLAN.md` — основной roadmap. Его старую формулировку Maven в PLAN следует читать с уточнением `DEVELOPMENT_PLAN_STAGE3_ADDENDUM.md`, которое разрешает Maven только после `RUN`.
- `DEVELOPMENT_PLAN_STAGE5_TASK_CONTEXT_ADDENDUM.md` — спецификация общего task transcript и research-only completion.
- `DEVELOPMENT_PLAN_STAGE5_ADDENDUM.md` — сводный историко-технический документ Stage 5; раздел о независимых Research/Execution histories superseded новым Task Context Addendum.
- `DEVELOPMENT_PLAN_GATE6_ADDENDUM.md` — актуальные требования к текущему этапу Task Execution Reporting & Historical Context.
- `SESSION_PLAN_FEATURE_PLAN.md` — исторический документ, привязанный к старой ветке/commit/version. Не использовать как актуальный статус; после переноса уникальных правил session-plan lifecycle его можно удалить.
