# Local Agent Harness — журнал реализации

**Последнее обновление:** 2026-12-20  
**Рабочая ветка:** `feature/tool-call-deduplicator`  
**Проверенный HEAD:** `d1c7bb15a86dbec4ea3dd7a743947ba7fdfa2648`  
**Версия проекта в `pom.xml`:** `1.8.8`  
**Java release:** `25`  
**Build tool:** Maven `3.9.6`  
**JSON:** Jackson `2.18.12`  
**Tests:** JUnit Jupiter `5.10.2`

> Этот документ отражает состояние ветки и результаты, подтверждённые пользователем. Изменения документа подготовлены отдельно и не записаны в GitHub.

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

Последний результат подтверждён пользователем:

```text
Tests run: 407, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

После Session Plan Stage 3 пользователь также подтвердил ручной E2E: PLAN запросил `RUN` и показал `BUILD FAILED`; затем AGENT запросил `APPROVE`, изменил разрешённый файл, отдельно запросил `RUN` и получил `BUILD SUCCESS`.

**Gate 6 остаётся `NOT PASSED`.** Успешный Maven suite и отдельные ручные сценарии не заменяют полный Gate checklist.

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
| Session Plan Stage 3 — Maven in PLAN/AGENT research | DONE | Ручной PLAN/AGENT Maven E2E подтверждён |
| Session Plan Stage 4 — dynamic approved file-scope extension | DONE | 372 tests; ALLOW/CANCEL/persistence подтверждены |
| ConsoleInput — approval timeout | MANUAL PARTIAL | 379 tests green; полный 10-минутный timeout вручную подтверждён; сохранение следующей строки после timeout отдельно не проверено |
| Research efficiency | MANUAL PARTIAL | 382 tests green; Maven-first и targeted research продемонстрированы; все сценарии минимального исследования не закрыты |
| Tool result deduplication | MANUAL PARTIAL | 398-test milestone подтверждён; повторное чтение внутри Research возвращает pointer |
| Task context continuity / research-only | MAVEN PASSED; MANUAL PARTIAL | 407 tests green; research-only сценарий A пройден; межфазная дедупликация Research → Execution отдельно не подтверждена |
| Gate 6 — readiness | NOT PASSED | Открыты TaskExecutionReport aggregation, исторический context freshness и оставшиеся ручные проверки |

## 3. Session Plan и безопасность

Подтверждённые правила:

1. Сессия владеет активным планом; PLAN создаёт draft, AGENT утверждает его при первом выполнении и переиспользует согласно lifecycle-командам.
2. `/plan new` и `/plan update` предназначены для новой редакции или обновления плана на основании истории.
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

В том же логе задача получила состояние `COMPLETED`, а execution report — `PARTIAL_SUCCESS` из-за отклонённого approval. Это не привело к несанкционированным изменениям, но пользовательский статус завершения и итог отчёта следует согласовать в рамках Gate 6 review.

## 5. Открытые Gate 6 blockers

### 5.1. Агрегация TaskExecutionReport

В задаче, где первый `mvn test` завершился `BUILD FAILED`, а повторный после исправления — `BUILD SUCCESS`, отчёт сохранил:

- `Outcome: PARTIAL_SUCCESS`;
- обе validation attempts: `FAILED`, затем `PASSED`;
- старую ошибку Maven в `Needs attention`.

История попыток должна сохраняться. Однако текущая валидация того же логического target должна определяться последней завершённой применимой проверкой. Успешный повтор не должен оставлять более ранний failure активным. Неудачная последняя попытка, напротив, должна оставаться актуальной. Разные Maven goals / test targets нельзя безусловно объединять.

### 5.2. Исторический контекст и свежесть сведений

В следующей задаче той же сессии Research Summary повторно содержал старый `BUILD FAILED` и старое описание кода, хотя файлы были исправлены, а повторный Maven прошёл.

Новый лог с задачей создания `Divider.java` также показал, что в контекст итогового ответа попадает старый Research Summary и старый approved plan, включая прежние сведения о `Summarizer`/`Multiplier`. Эти данные должны сохраняться как история, но не выдаваться за текущее состояние workspace или требования новой задачи.

Нужно различать:

- актуальные факты текущей задачи;
- последние подтверждённые проверки для текущего workspace/target;
- исторические результаты предыдущих задач/попыток;
- активную редакцию session plan и контекст конкретной новой задачи.

### 5.3. Оставшиеся ручные проверки перед Gate 6

- межфазная дедупликация: Research читает файл, Execution после approval повторно читает неизменившийся файл и получает pointer на результат Research;
- изменившийся между Research и Execution файл возвращает полный новый результат;
- после 10-минутного approval timeout следующая строка `/help` остаётся в очереди и обрабатывается REPL;
- неправильный approval token и EOF безопасно отклоняют операцию;
- финальная проверка статусов `COMPLETED` / `PARTIAL_SUCCESS` / `FAILED` для отказанного approval;
- полный Gate 6 end-to-end checklist.

## 6. Следующий этап — Task Execution Reporting & Historical Context

**Статус: PLANNED — следующий этап разработки.** Спецификация и критерии приёмки находятся в `DEVELOPMENT_PLAN_GATE6_ADDENDUM.md`.

Основные работы:

1. Исправить агрегацию `TaskExecutionReport`: сохранить все попытки, вычислять актуальный результат по логическому target проверки, корректно строить `Needs attention` и итог `Outcome`.
2. Разделить текущие сведения и исторические summaries с явной provenance (task ID, validation attempt, timestamp, workspace/target). Старый failure не должен выглядеть актуальным после успешной повторной проверки.
3. Проверить границы session plan и task context при продолжении работы и при новой независимой задаче.
4. Добавить unit/integration tests на `FAILED → fix → PASSED`, обратный порядок, разные validation targets, следующую задачу с устаревшей историей и отказ approval по timeout.
5. После исправлений выполнить полный Maven suite на Java 25.
6. Повторить оставшиеся ручные проверки и Gate 6 review.

## 7. Решение о Gate 6

Gate 6 остаётся `NOT PASSED`, пока:

- открытые дефекты 5.1 и 5.2 не исправлены и не покрыты тестами;
- полный Maven suite после исправлений не подтверждён пользователем;
- межфазная передача контекста и оставшиеся проверки ConsoleInput не подтверждены;
- не пройден полный end-to-end checklist из `DEVELOPMENT_PLAN.md` с учётом нормативных addenda.

После Gate 6 можно переходить к Stage 7 — Persistence и восстановление сессий. Desktop UI (Stage 8), Packaging (Stage 9) и Multi-workspace (Stage 10) остаются последующими этапами.

## 8. Документы и их актуальность

- `DEVELOPMENT_PLAN.md` — основной roadmap. В части Maven в PLAN его старый текст должен читаться вместе с уточнением `DEVELOPMENT_PLAN_STAGE3_ADDENDUM.md`, которое разрешает Maven только после `RUN`.
- `DEVELOPMENT_PLAN_STAGE5_TASK_CONTEXT_ADDENDUM.md` — актуальная спецификация общего task transcript и research-only completion; статус обновлён по результатам 407 тестов и ручного сценария A.
- `DEVELOPMENT_PLAN_STAGE5_ADDENDUM.md` — сохранять как сводный историко-технический документ Stage 5. Его исходный раздел о независимых Research/Execution histories superseded новым Task Context Addendum.
- `SESSION_PLAN_FEATURE_PLAN.md` — исторический документ, привязанный к старой ветке/commit/version. Не использовать как актуальный статус. После переноса уникальных правил session-plan lifecycle в основной план или соответствующие addenda файл можно удалить.
