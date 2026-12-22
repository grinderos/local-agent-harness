# Local Agent Harness — журнал реализации

**Последнее обновление:** 2026-12-22  
**Рабочая ветка:** `feature/persistence-session-repository`  
**Базовый HEAD Stage 7:** `eedb569f2e66f0be1d076613c2b33df44692d629` (`develop` на момент создания feature branch)  
**Текущий HEAD `main`:** `d600fad7ffee20718186a5985abc3c947a2eada6` (merge PR #17)  
**Состояние веток:** feature branch основана на актуальном `develop`; `main` уже содержит этот базовый код через PR #17.  
**Версия проекта в `pom.xml`:** `1.9.0`  
**Java release:** `25`  
**Build tool:** Maven `3.9.6`  
**JSON:** Jackson `2.18.12`  
**Tests:** JUnit Jupiter `5.10.2`

## 1. Итоговое состояние

**Gate 6: PASSED**

Gate 6 — готовность Core и Console к контролируемой разработке Harness локальной моделью — пройден. Пользователь подтвердил полный Maven suite на Java 25 и ручные end-to-end сценарии, перечисленные ниже.

Последний подтверждённый полный Maven suite на текущем коде `develop`:

```text
Tests run: 417, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Дополнительно проверена release-упаковка версии `1.9.0`: собранный shaded JAR запускается через `java -jar`. При ручном запуске успешно проверены старт приложения, команда `/help` и штатное завершение через `/exit`.

Gate 6 означает готовность к **контролируемой** разработке локальной моделью, а не автономное право менять архитектуру, Git или удалённый репозиторий. Архитектуру, безопасность, публичные контракты и крупные изменения продолжает проверять человек.

## 2. Проверенная конфигурация и изменения ветки

На текущем `develop`:

- версия Maven artifact — `1.9.0`;
- Java compiler release — `25`;
- Jackson — `2.18.12`;
- JUnit Jupiter — `5.10.2`;
- `maven-shade-plugin` версии `3.5.1` формирует исполняемый JAR с `Main-Class: harness.Main`;
- default PolyStrata model — `qwen4-35b-a3b-ud-q4_k_xl`.

Сгенерированный `dependency-reduced-pom.xml` отсутствует в Git. Путь `/dependency-reduced-pom.xml` добавлен в `.gitignore`; файл не является исходным документом проекта и не должен коммититься.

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
- Target различает Maven goal и optional test class; `clean` не создаёт отдельного target.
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

## 7. Подготовка релизной версии 1.9.0

### 7.1. Состояние Git

На момент проверки:

- `develop` = `c800114db404d2c420997edd5530293ec9d9b21d`;
- `main` = `54770f00686be79dafadb9222c1d4c6901561c1d`;
- `develop` опережает `main` на 49 коммитов и не отстаёт от неё;
- merge base совпадает с текущим HEAD `main`;
- PR #16 (`feature/task-exec-reporting` → `develop`) уже слит.

Таким образом, `develop` содержит накопленные изменения разработки и готов к отдельному review/слиянию в `main`. Само слияние выполняет пользователь.

### 7.2. Проверка release-кандидата

Пользователь подтвердил следующие проверки на текущем коде `develop`:

1. Полный Maven suite: `417 tests`, `0 failures`, `0 errors`, `1 skipped`, `BUILD SUCCESS`.
2. Исполняемый JAR `local-agent-harness-1.9.0.jar` успешно запущен командой:

   ```powershell
   java -jar local-agent-harness-1.9.0.jar
   ```

3. В запущенном приложении проверены `/help` и `/exit`; справка выведена корректно, приложение завершилось штатно.
4. До этой документационной правки `git status --short` не выводил изменений.
5. До этой документационной правки `git diff --check` не выводил ошибок.
6. `dependency-reduced-pom.xml` отсутствует в Git и игнорируется.

Следовательно, функциональная проверка текущего release-кандидата `1.9.0`, тестовый suite и smoke test исполняемого JAR пройдены. Изменения этого файла являются только документационными; повторный Maven suite из-за них не требуется.

## 8. Stage 7 — Persistence и восстановление сессий

**Статус: IN PROGRESS.** Разработка ведётся в `feature/persistence-session-repository`. Версия проекта в `pom.xml` на проверенной базе ветки — `1.9.1`; в рамках текущего подэтапа версию и зависимости менять не требуется.

### 8.1. Решение по хранению

- Выбран JSON на базе существующего Jackson; новая зависимость не добавляется.
- Каталог по умолчанию: `${user.home}/.local-agent-harness`; переопределение — `HARNESS_DATA_DIR`.
- Сессии и задачи хранятся раздельно: `sessions.json` и `tasks.json`.
- Оба формата используют `schemaVersion`; неизвестная версия и повреждённый файл должны приводить к явной ошибке.
- Запись выполняется во временный файл в том же каталоге и заменяет предыдущий файл только после успешной сериализации.

### 8.2. Stage 7.1 — Session persistence — PASS

Реализован и подключён `JsonSessionRepository`:

- сохраняются ID/title/mode/workspace/model settings/messages/plan state;
- `Path`, `Instant` и `Duration` сериализуются через persistence DTO в строковом виде;
- API key value не сохраняется; хранится только имя environment variable;
- отсутствующий файл создаёт пустое хранилище; повреждённый JSON, неизвестная версия schema и повторяющиеся IDs отклоняются;
- запись выполняется через временный файл и замену готового snapshot; при ошибке записи состояние repository в памяти откатывается.

**Подтверждение пользователя от 2026-12-22:**

```text
Tests run: 426, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Дополнительно вручную подтверждены:

- после перезапуска приложения сохранился прежний session ID;
- следующий вопрос без явного повторения темы был обработан моделью с учётом предыдущего диалога;
- пользователь проверил `sessions.json` и подтвердил наличие сохранённой информации.

Console REPL не печатает старые сообщения в консоль при старте и показывает обычную стартовую строку. Это ожидаемое текущее поведение frontend, а не потеря истории: сообщения восстановлены в `ChatSession.messages()` и доступны Application Layer. Отображение transcript в окне чата относится к Stage 8 — Desktop UI; в Stage 7 ради этого не добавляется console-specific логика.

### 8.3. Stage 7.2 — Task persistence — IMPLEMENTATION PREPARED, VALIDATION PENDING

Подготовлена реализация `JsonTaskRepository` и подключение `tasks.json` в `Main`:

- постоянная реализация существующего `TaskRepository`; контракт и `TaskManager` не изменяются;
- сохраняются все поля `TaskSnapshot`: IDs, mode/state, user request, Research summary/tool names, `AgentPlan`, approval, response/failure и timestamps;
- полностью сохраняется `TaskExecutionReport`: `toolExecutions`, `fileChanges`, все `validations`, `attentionItems`, `startedAt` и `completedAt`;
- вложенные timestamps и enum values представлены в persistence DTO явно; дополнительный Jackson module не нужен;
- `schemaVersion`, проверка duplicate task IDs, отказ на повреждённом/неподдерживаемом формате;
- временный файл + atomic replace (с обычным replace fallback при неподдерживаемом `ATOMIC_MOVE`);
- rollback in-memory snapshot и save order, если запись на диск завершилась ошибкой;
- сохранение порядка задач с одинаковым `updatedAt`.

Добавлены 9 unit tests для task repository и 1 integration test, проверяющий, что после повторного открытия хранилища историческая задача и Maven результат снова попадают в historical task context.

Последний пользовательский Maven suite до применения Stage 7.2: **426 tests, 0 failures, 0 errors, 1 skipped**. Новые тесты ещё не запускались пользователем на целевом JDK 25; ожидаемый полный suite при неизменной базе — 436 tests, 0 failures, 0 errors, 1 skipped.

### 8.4. Ограничения и следующие проверки

- Пока `TaskExecutionReport` сохраняется при завершении задачи. При аварийном завершении процесса посреди задачи последний snapshot может остаться в нетерминальном состоянии и не содержать событий, которые ещё находились в оперативном `TaskExecutionRecorder`. Автоматическое возобновление таких задач запрещено; обработка stale tasks относится к 7.3.
- `tasks.json` содержит введённые пользователем запросы, Research summary, планы и execution report. Они могут содержать чувствительные сведения; универсальная redaction policy ещё не реализована.
- После 7.2 предстоит 7.3 — recovery нетерминальных задач и проверка связности session/task; затем 7.4 — version migration, backup/retention и политика чувствительных данных.
