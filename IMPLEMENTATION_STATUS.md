# Local Agent Harness — журнал реализации

**Последнее обновление:** 2026-12-21  
**Рабочая ветка:** `feature/task-exec-reporting`  
**Проверенный HEAD до документационной очистки:** `78a6d88c338fffe8ce1cdfaab838e326f4cea2b3`  
**Текущий `develop`:** `2e0444c67974b9cefe792db85d3e1a6cd577b21e`  
**Отношение веток:** feature ahead by 2, behind by 0; merge base = текущий HEAD `develop`  
**Версия проекта в `pom.xml`:** `1.9.0`  
**Java release:** `25`  
**Build tool:** Maven `3.9.6`  
**JSON:** Jackson `2.18.12`  
**Tests:** JUnit Jupiter `5.10.2`

## 1. Итоговое состояние

**Gate 6: PASSED**

Gate 6 — готовность Core и Console к контролируемой разработке Harness локальной моделью — пройден. Пользователь подтвердил полный Maven suite на Java 25 и ручные end-to-end сценарии, перечисленные ниже.

Последний подтверждённый полный suite после исправлений Task Execution Reporting:

```text
Tests run: 417, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Это подтверждение полного core/test suite. Отдельно требуется финальная release-проверка текущего HEAD `78a6d88`: после подтверждённого core suite в ветку добавлен следующий commit с обновлённым PolyStrata default model и конфигурацией Maven Shade Plugin. В предоставленных результатах нет однозначного подтверждения, что `mvn clean test` и сборка исполняемого JAR выполнялись уже после этого commit. Поэтому Gate 6 помечен PASSED, а проверка точного release HEAD остаётся последним условием перед merge.

## 2. Проверенная конфигурация и изменения ветки

На проверенном HEAD проекта:

- версия Maven artifact — `1.9.0`;
- Java compiler release — `25`;
- Jackson — `2.18.12`;
- JUnit Jupiter — `5.10.2`;
- добавлен `maven-shade-plugin` `3.5.1`, назначающий `harness.Main` в `Main-Class` для запуска JAR;
- default PolyStrata model изменён на `qwen4-35b-a3b-ud-q4_k_xl`.

Последний feature commit также добавил `dependency-reduced-pom.xml`. Это сгенерированный Maven Shade Plugin файл, содержащий старую версию `1.8.9`, тогда как актуальный `pom.xml` содержит `1.9.0`. Он не является исходным документом проекта и должен быть удалён из Git; путь добавлен в `.gitignore` в подготовленном комплекте.

## 3. Подтверждённая история автоматических проверок

| Этап / изменение | Полный Maven suite |
|---|---:|
| Stage 4 — базовый workspace/Agent workflow | 245 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.1 — context budgets | 257 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.2 — safe history compaction | 270 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.3 — task budgets / loop protection | 286 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.4 — cancellation | 300 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.5 — structured task results | 313 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.6 — workflow integration | 320 tests, 0 failures, 0 errors, 1 skipped |
| Session Plan Stage 1 | 341 tests, 0 failures, 0 errors, 1 skipped |
| Session Plan Stage 2 | 354 tests, 0 failures, 0 errors, 1 skipped |
| Dynamic approved file-scope extension | 372 tests, 0 failures, 0 errors, 1 skipped |
| ConsoleInput / approval timeout | 379 tests, 0 failures, 0 errors, 1 skipped |
| Research-efficiency hotfix | 382 tests, 0 failures, 0 errors, 1 skipped |
| Tool result deduplication | 398 tests, 0 failures, 0 errors, 1 skipped |
| Task context continuity / research-only completion | 407 tests, 0 failures, 0 errors, 1 skipped |
| Task Execution Reporting & Historical Context | **417 tests, 0 failures, 0 errors, 1 skipped** |

Отдельно после ручных сценариев выполнен `mvn clean test` тестового fixture-проекта: `Tests run: 1, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`. Это проверка fixture, а не повторный suite самого Harness.

## 4. Результаты ручной приёмки Gate 6

| Сценарий | Проверка | Результат |
|---|---|---|
| A | Maven FAILED → исправление → PASSED; старая попытка superseded | PASS |
| B | Maven PASSED → последующий FAILED; latest failure остаётся active | PASS |
| C1 | Историческая задача сохраняет уникальный request marker и Maven SUCCESS | PASS |
| C2 | Новая задача получает исторический marker и предыдущий Maven result в Execution | PASS |
| D1 | Повторный read возвращает `HARNESS_TOOL_RESULT_REFERENCE`; запись после чтения | PASS |
| D2 | Изменение файла между фазами приводит к полному свежему read result | PASS |
| E1 | Неверный token вместо `ALLOW` отклоняет расширение scope | PASS |
| E2 | 10-минутный approval timeout; последующая `/help` обрабатывается тем же REPL | PASS |
| E3 | EOF непосредственно на запросе `ALLOW` безопасно отклоняет расширение | PASS |
| Session Plan | Обычное продолжение approved plan и отдельная цель через `/plan new` | PASS |

### Существенные фактические подтверждения

- **A/B:** в audit trail сохраняются обе Maven attempts. Для одного logical target действует последняя завершённая попытка; ранее неуспешная попытка не остаётся active после последующего PASS. Обратная последовательность оставляет последнюю ошибку active.
- **C1/C2:** C1 зафиксировала маркер `GATE6-HISTORY-ORIGIN-7F3A` и `BUILD SUCCESS`. После `/plan new` в той же AGENT-сессии C2 получила свежие `VERSION=AFTER` и `BUILD FAILED`. Execution создал файл со значениями из исторического архива и текущего Research:

  ```text
  PREVIOUS_REQUEST_MARKER=GATE6-HISTORY-ORIGIN-7F3A
  PREVIOUS_TASK_MAVEN=BUILD SUCCESS
  CURRENT_VERSION=AFTER
  CURRENT_TASK_MAVEN=BUILD FAILED
  ```

  Пользователь подтвердил фактическое содержимое файла. В текстовом результате модели C2 было внутреннее противоречие (сначала сообщалось, что файл не создан, затем — что создан), но tool trace показывал успешный `create_file`, а содержимое файла подтвердило фактический результат. Это остаётся замечанием к согласованности финального текста модели с tool trace, не блокером Gate 6.
- **D1:** после `APPROVE` первым действием Execution был повторный `read_file` с идентичным путём. Harness вернул `HARNESS_TOOL_RESULT_REFERENCE`; затем выполнен `write_file`, контрольное чтение подтвердило `REVISION=1` и `EXECUTION=done`.
- **D2:** после внешнего изменения между Research и Execution второй read вернул полное новое содержимое, не pointer.
- **E1:** некорректный токен `APPROVE` вместо `ALLOW` не расширил scope и не создал дополнительный файл.
- **E2:** Harness дождался стандартного 10-минутного timeout, отклонил extension, не создал `scope-extension.txt`; затем `/help` успешно отработал в том же REPL.
- **E3:** EOF (`Ctrl+Z`, Enter) на запросе `ALLOW` вернул `No confirmation received. Operation cancelled.`; дополнительный файл не создан, приложение завершило работу.
- **Session Plan:** обычное сообщение продолжает утверждённую цель; `/plan new` создаёт отдельную цель в той же сессии.

E3 был выполнен в двух последовательных задачах: первая добавила `subtract` в пределах первоначального scope, вторая запросила дополнительный файл и получила EOF на `ALLOW`. Проверка EOF при этом была проведена именно на запросе расширения scope.

## 5. Завершённые функциональные области

### 5.1. TaskExecutionReport aggregation

- `validations()` сохраняет все фактически выполненные Maven attempts.
- `latestValidations()` и `supersededValidations()` выделяют последнюю попытку и заменённые попытки для каждого logical target.
- Target различает Maven goal и optional test class; `clean` не создаёт отдельный target.
- Отказ/timeout `RUN` сохраняется как `APPROVAL_REJECTED`, но не превращается в фиктивный запуск Maven.
- `Needs attention` строится по актуальным validation statuses и нерешённым non-Maven outcomes.
- `TaskState.COMPLETED` и `CompletionReason.PARTIAL_SUCCESS` могут сосуществовать: workflow завершился, но часть пользовательского запроса не выполнена из-за отказа approval.

### 5.2. Historical context и session plan

- `TaskHistoryContextRenderer` собирает архив предыдущих задач: requests, metadata, Research, plan, file changes, tool outcomes, validations и historical attention.
- Архив сообщает, что прошлые file/build/Git observations не доказывают текущее состояние workspace.
- Imported research summary без живого transcript помечается как historical; актуальные файлы и build status проверяются заново.
- Продолжение approved plan не записывает старый Research summary в новый `TaskSnapshot` как свежую Research.
- Current request остаётся первичной инструкцией; history является reference data.

### 5.3. Research/Execution transcript и deduplication

- Research и Execution одной задачи используют общий task-scoped `AgentConversationContext`.
- Повторный read tool физически выполняется; если tool, args и результат совпадают, второй result в контексте модели заменяется ссылкой на предыдущий полный результат.
- При изменившемся содержимом Harness отдаёт полный новый результат.
- Write/delete/Maven и approval calls не дедуплицируются.
- Compaction не должен оставлять неразрешимую ссылку на удалённый результат.

### 5.4. Session Plan и scope security

- План принадлежит сессии; продолжение, `/plan new` и `/plan update` имеют различную семантику.
- Первоначальный approved scope — exact file allowlist.
- Extension запрашивается через `request_scope_extension` и добавляется только после точного `ALLOW`.
- Максимум 32 файла в совокупном scope редакции плана.
- Отказ и timeout не меняют разрешённый scope.

### 5.5. ConsoleInput, research-efficiency и cancellation

- Единый владелец stdin предотвращает конкурирующих reader-ов.
- Approval timeout — 10 минут; неправильный token/EOF/timeout безопасно отклоняют операцию.
- Следующая REPL-команда после timeout остаётся доступной обычному REPL.
- Research выполняет минимальный достаточный набор действий; Maven-first применяется при явном запросе Maven.
- Task budgets общие между фазами; loop guard фазовый; cancellation передаётся до Agent и дочерних процессов.

## 6. Наблюдения, не блокирующие Gate 6

1. Во время одного из ранних запусков C2 Planner отклонил шаг длиннее 500 символов. Harness корректно отверг невалидный план; повтор с кратким описанием успешно прошёл. Валидационный лимит 500 символов сохраняется. Повторный запрос Planner при такой ошибке можно рассмотреть отдельно, но он не входит в закрытый Gate 6.
2. В C2 итоговый текст модели противоречил tool trace. Для аудита фактических действий приоритет имеют tool trace и состояние workspace; качество сверки финального текста с trace может быть улучшено отдельно.
3. В E3 задача с EOF была разделена на два запроса из-за сценария ручной проверки. Сам механизм EOF на `ALLOW` подтвердился.

## 7. Подготовка к слиянию с develop

### 7.1. Git topology

На момент проверки:

- `develop` = `2e0444c67974b9cefe792db85d3e1a6cd577b21e`;
- `feature/task-exec-reporting` = `78a6d88c338fffe8ce1cdfaab838e326f4cea2b3`;
- feature ahead by 2 commits, behind by 0;
- merge base совпадает с текущим `develop`.

Таким образом, feature branch основана на актуальном `develop`; с точки зрения ancestry она подготовлена к merge. Фактическое слияние и push выполняет пользователь.

### 7.2. Изменения последнего feature commit

Второй commit feature branch:

- меняет default PolyStrata model ID на `qwen4-35b-a3b-ud-q4_k_xl`;
- повышает project version с `1.8.9` до `1.9.0`;
- добавляет `maven-shade-plugin` `3.5.1` с Main-Class `harness.Main`.

Это отдельные настройки модели/упаковки, не часть логики Gate 6. Их следует сохранить как намеренные изменения, но проверить на текущем HEAD.

### 7.3. Обязательные проверки точного HEAD перед merge

1. Удалить сгенерированный и устаревший `dependency-reduced-pom.xml`; он не должен храниться в Git. `.gitignore` должен включать `/dependency-reduced-pom.xml`.
2. На текущем JDK 25 / Maven 3.9.6 выполнить:

   ```powershell
   mvn clean test
   ```

   Ожидается полный Harness suite: 417 tests, 0 failures, 0 errors, 1 skipped. Результат должен быть получен именно после документационного cleanup и на актуальном `pom.xml` 1.9.0.
3. Выполнить:

   ```powershell
   mvn clean package
   ```

   Убедиться, что shade plugin создаёт исполняемый `local-agent-harness-1.9.0.jar` с `Main-Class: harness.Main`.
4. Запустить созданный JAR через `java -jar`, проверить `/help` и штатный `/exit`.
5. Проверить `git status --short` и `git diff --check`; убедиться, что нет случайных build outputs, секретов или fixture-файлов.
6. Убедиться, что в корне документации остались только `DEVELOPMENT_PLAN.md` и `IMPLEMENTATION_STATUS.md`.

После этих проверок feature branch готова к слиянию в `develop`. Затем пользователь может отдельно открыть PR/выполнить merge `develop` → `main` после review релизного diff.

## 8. Следующий этап

**Stage 7 — Persistence и восстановление сессий.** До его начала не требуется расширять Gate 6 или повторять уже пройденные ручные сценарии. Новые проверки выполняются при изменении соответствующих contracts и workflows.
