# Local Agent Harness — журнал реализации

- **Последнее обновление:** 2026-12-26
- **Рабочая ветка:** `feature/persistence-storage-audit`
- **Состояние ветки:** изменения Задач A, B, C и D Stage 7.4.1 закоммичаны и опубликованы пользователем в ветке `feature/persistence-storage-audit` (Задача A — коммит `81720e027c3506714e16711bb653d03b666344b3`; Задача D — коммит `49f376e9f16456187d1b18e984ca3a1a7e1dfefb`, «Задача 7.4.1 D — итог аудита и точечные исправления»); рабочее дерево на начало настоящей сессии было чистым и синхронизировано с `origin`; в рабочем дереве находятся только незакоммиченные документальные исправления подподэтапа D.1 (`STORAGE_AUDIT.md` и правки этого журнала) — D.1 не закоммичена и не опубликована (commit/push выполняет пользователь); в `main` не слито
**Последний известный HEAD `main`:** `d600fad7ffee20718186a5985abc3c947a2eada6` (merge PR #17)  
**Версия проекта в `pom.xml`:** `1.9.4`  
**Java release:** `25`  
**Build tool:** Maven `3.9.6`  
**JSON:** Jackson `2.18.12`  
**Tests:** JUnit Jupiter `5.10.2`

## 1. Итоговое состояние

**Gate 6: PASSED**  
**Stage 7.1–7.3: PASS**  
**Stage 7.4.1 (storage audit): PASS — аудит чтения/валидации (Задача A), записи/rollback (Задача B), schema compatibility (Задача C) и итоговая документация (Задача D) JSON-хранилищ выполнен; подтверждённых production-дефектов не найдено, production-код не изменялся; итоги аудита зафиксированы в `STORAGE_AUDIT.md` в корне проекта; зафиксирована односторонность миграции `tasks.json` v1 → v2 (downgrade-совместимость не гарантируется).**  
**Stage 7.4 (policy): PLANNED — требуется согласовать и реализовать оставшуюся политику backup/retention/data safety (подэтап 7.4.2 PLANNED); encryption-at-rest/redaction отложены в backlog 7.4.3; backup/retention вне области 7.4.1.**

Gate 6 — готовность Core и Console к контролируемой разработке Harness локальной моделью — пройден. Пользователь подтвердил полный Maven suite на Java 25 и ручные end-to-end сценарии.

Последний запущенный Maven suite на рабочей ветке (Stage 7.4.1, Задача D — повторная проверка после документационных изменений, 2026-12-26, `mvn clean test`):

```text
Tests run: 496, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Эти 496 теста включают JSON persistence, restart recovery, удаление одной сессии, массовое удаление сессий, orphan task records и адресные тесты аудита хранения 7.4.1 (повреждённые и невалидные хранилища, невалидные доменные поля, сохранение файла при ошибке загрузки; write/rollback-тесты Задачи B — отсутствие *.tmp-остатков, rollback save и удаления при сбое atomic replace, сохранение последнего успешного snapshot и ordering; bulk-deletion rollback-тесты повторной верификации — отказ хранилища при `deleteAllExcept`/`deleteAllExceptSession`, восстановление состояния и ordering; schema migration-тесты Задачи C — round-trip v1 → v2, round-trip enum `INTERRUPTED` и отсутствие перезаписи v1-файла до первого реального save). Дополнительно пользователь вручную подтвердил сценарии restart recovery и удаления сессий, включая `/delete all`.

Gate 6 означает готовность к **контролируемой** разработке локальной моделью, а не автономное право менять архитектуру, безопасность, Git или удалённый репозиторий. Архитектуру, безопасность, публичные контракты и крупные изменения продолжает проверять человек.

## 2. Проверенная конфигурация

На проверенной рабочей ветке:

- версия Maven artifact — `1.9.4`;
- Java compiler release — `25`;
- Jackson — `2.18.12`;
- JUnit Jupiter — `5.10.2`;
- `maven-shade-plugin` версии `3.5.1` формирует исполняемый JAR с `Main-Class: harness.Main`;
- default PolyStrata model — `qwen4-35b-a3b-ud-q4_k_xl`.

Сгенерированный `dependency-reduced-pom.xml` не является исходным документом проекта и не должен коммититься. Путь `/dependency-reduced-pom.xml` добавлен в `.gitignore`.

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
| Task Execution Reporting & Historical Context | 417 tests, 0 failures, 0 errors, 1 skipped |
| Stage 7.1 — session persistence | 426 tests, 0 failures, 0 errors, 1 skipped |
| Stage 7.2 — task persistence | 436 tests, 0 failures, 0 errors, 1 skipped |
| Stage 7.3 — restart recovery and single-session deletion | 443 tests, 0 failures, 0 errors, 1 skipped |
| Stage 7.3 extension — bulk deletion (`/delete all`) | **449 tests, 0 failures, 0 errors, 1 skipped** |
| Stage 7.4.1 — storage audit (адресные тесты чтения/валидации) | **487 tests, 0 failures, 0 errors, 1 skipped** |
| Stage 7.4.1 — storage audit, Задача B (write/rollback-тесты) | **493 tests, 0 failures, 0 errors, 1 skipped** |
| Stage 7.4.1 — повторная верификация, bulk-deletion rollback-тесты | **495 tests, 0 failures, 0 errors, 1 skipped** |
| Stage 7.4.1 — storage audit, Задача C (schema compatibility) | **496 tests, 0 failures, 0 errors, 1 skipped** |
| Stage 7.4.1 — storage audit, Задача D (итоговая документация; повторный прогон suite) | **496 tests, 0 failures, 0 errors, 1 skipped** |

Отдельно после ручных сценариев Gate 6 выполнялся `mvn clean test` тестового fixture-проекта: `1 test, 0 failures, 0 errors, 0 skipped`, `BUILD SUCCESS`. Это проверка fixture, а не suite самого Harness.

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

Существенные подтверждения Gate 6:

- Для одного Maven logical target действует последняя завершённая попытка. Последовательность `FAILED → PASSED` снимает прежнюю ошибку из active `Needs attention`, но сохраняет попытку в истории; `PASSED → FAILED` оставляет последнюю ошибку active.
- Historical context передаёт прошлые requests, Research, plan, file changes, tool outcomes и validations как reference data. Старые наблюдения не выдаются за актуальное состояние workspace.
- Research и Execution используют общий task-scoped transcript. Идентичный повторный read может быть заменён ссылкой на предыдущий результат; при изменившемся содержимом возвращается полный новый результат.
- Session Plan продолжает approved plan, `/plan new` создаёт новую цель, `/plan update` предлагает новую редакцию.
- Некорректное подтверждение, timeout и EOF не расширяют approved file scope.

## 5. Завершённые функциональные области

### 5.1. TaskExecutionReport aggregation

- `validations()` сохраняет все фактически выполненные Maven attempts.
- `latestValidations()` и `supersededValidations()` выделяют последнюю попытку и заменённые попытки для каждого logical target.
- Target различает Maven goal и optional test class; `clean` не создаёт отдельного target.
- Отказ/timeout `RUN` сохраняется как `APPROVAL_REJECTED`, но не считается фактическим Maven запуском.
- `Needs attention` строится по актуальным validation statuses и нерешённым non-Maven outcomes.
- `TaskState.COMPLETED` и `CompletionReason.PARTIAL_SUCCESS` могут сосуществовать: workflow завершился, но часть запроса не выполнена из-за отказа approval.

### 5.2. Historical context, Research/Execution transcript и deduplication

- `TaskHistoryContextRenderer` собирает архив предыдущих задач: requests, metadata, Research, plan, file changes, tool outcomes, validations и historical attention.
- Исторические file/build/Git observations не доказывают текущее состояние workspace; при необходимости данные проверяются заново.
- Research и Execution одной задачи используют общий task-scoped `AgentConversationContext`.
- Повторный read tool физически выполняется; при полном совпадении tool, аргументов и успешного результата второй result в контексте модели заменяется ссылкой на предыдущий.
- Изменившееся содержимое возвращается полностью. Write/delete/Maven и approval calls не дедуплицируются.
- Compaction не должен оставлять неразрешимую ссылку на удалённый результат.

### 5.3. Session Plan и scope security

- План принадлежит сессии; продолжение, `/plan new` и `/plan update` имеют различную семантику.
- Первоначальный approved scope — exact file allowlist.
- Extension запрашивается через `request_scope_extension` и добавляется только после точного `ALLOW`.
- Максимум 32 файла в совокупном scope редакции плана.
- Отказ и timeout не меняют разрешённый scope.

### 5.4. ConsoleInput, research-efficiency и cancellation

- Единый владелец stdin предотвращает конкурирующих reader-ов.
- Approval timeout — 10 минут; неправильный token/EOF/timeout безопасно отклоняют операцию.
- Следующая REPL-команда после timeout остаётся доступной обычному REPL.
- Research выполняет минимальный достаточный набор действий; Maven-first применяется при явном запросе пользователя.
- Task budgets общие между фазами; loop guard фазовый; cancellation передаётся до Agent и дочерних процессов.

## 6. Наблюдения, не блокирующие Gate 6

1. В одном из ранних запусков C2 Planner отклонил шаг длиннее 500 символов. Harness корректно отверг невалидный план; повтор с кратким описанием успешно прошёл. Валидационный лимит 500 символов сохраняется.
2. В C2 итоговый текст модели противоречил tool trace. Для аудита фактических действий приоритет имеют tool trace и состояние workspace; согласованность финального текста модели с trace может быть улучшена отдельно.
3. E3 был выполнен в двух последовательных задачах; EOF на запросе `ALLOW` безопасно отклонил расширение scope.

## 7. Историческая проверка release 1.9.0

На момент проверки release-кандидата 1.9.0:

- `main` = `54770f00686be79dafadb9222c1d4c6901561c1d`;
- PR #17 перенёс проверенную базу `develop` в `main`; последний известный HEAD `main` — `d600fad7ffee20718186a5985abc3c947a2eada6`;
- полный suite составлял 417 tests, 0 failures, 0 errors, 1 skipped;
- исполняемый `local-agent-harness-1.9.0.jar` запускался через `java -jar`, команды `/help` и `/exit` проверены.

Этот раздел сохранён как историческая запись. Текущая рабочая ветка развивает проект дальше и имеет версию `1.9.4`.

## 8. Stage 7 — Persistence и восстановление сессий

**Общий статус: IN PROGRESS — подэтапы 7.1, 7.2 и 7.3 приняты; Stage 7.4.1 storage audit выполнен (Задача A — чтение/валидация; Задача B — запись/rollback); Stage 7.4 (policy) предстоит.**

Цель: сохранять пользовательскую работу между запусками приложения: историю сообщений, планы, задачи и фактические результаты выполнения.

### 8.1. Решение по хранению

- Выбран JSON на базе существующего Jackson; новая зависимость не добавляется.
- Каталог по умолчанию: `${user.home}/.local-agent-harness`; переопределение — `HARNESS_DATA_DIR`.
- Сессии и задачи хранятся раздельно: `sessions.json` и `tasks.json`.
- Каждый файл содержит `schemaVersion`; неизвестная версия и повреждённый файл приводят к явной ошибке, а не к созданию пустого хранилища.
- Запись выполняется во временный файл в том же каталоге с последующей атомарной заменой, когда файловая система поддерживает `ATOMIC_MOVE`.
- Java `Path`, `Instant` и `Duration` представляются в persistence DTO строками; дополнительный Jackson Java Time модуль не требуется.
- Значения API keys не входят в `ModelSettings`: хранится только имя переменной окружения, из которой ключ читается во время работы.

### 8.2. Stage 7.1 — Session persistence — PASS

Реализован и подключён `JsonSessionRepository`:

- сохраняются ID/title/mode/workspace/model settings/messages/plan state;
- отсутствующий файл создаёт пустое хранилище; повреждённый JSON, неизвестная версия schema и повторяющиеся IDs отклоняются;
- запись выполняется через временный файл и замену готового snapshot; при ошибке записи состояние repository в памяти откатывается.

Пользователь подтвердил `426 tests, 0 failures, 0 errors, 1 skipped`, восстановление прежнего session ID после перезапуска, продолжение диалога с использованием предыдущего контекста и наличие данных в `sessions.json`.

Console REPL не печатает предыдущий transcript при старте. Сообщения находятся в `ChatSession.messages()`; их визуализация относится к Stage 8 — Desktop UI.

### 8.3. Stage 7.2 — Task persistence — PASS

Реализован и подключён `JsonTaskRepository`:

- сохраняются все поля `TaskSnapshot`: IDs, mode/state, user request, Research summary/tool names, `AgentPlan`, approval, response/failure и timestamps;
- полностью сохраняется `TaskExecutionReport`: все tool executions, file changes, Maven validation attempts, attention items и timestamps;
- `tasks.json` поддерживает schema v1 и текущую schema v2; новые записи сохраняются в schema v2;
- запись выполняется через временный файл и atomic replace; при ошибке записи in-memory snapshot и порядок восстановления откатываются.

Пользователь подтвердил полный suite `436 tests, 0 failures, 0 errors, 1 skipped`.

### 8.4. Stage 7.3 — Restart recovery и управление удалением сессий — PASS

**Restart recovery:**

- При старте `TaskRecoveryService` находит задачи, оставшиеся в нетерминальном состоянии, помечает их `INTERRUPTED` и сохраняет результат.
- Задачи не возобновляются автоматически; повторное исполнение требует нового явного пользовательского действия.
- Orphan task records (задачи, ссылающиеся на отсутствующую сессию) диагностируются и сохраняются, а не удаляются молча.
- Восстановить можно только последний сохранённый `TaskSnapshot`; события, не записанные до аварии из оперативного recorder, восстановить нельзя.

**Удаление одной сессии:**

- `/delete <session-id>` удаляет сессию и все связанные task reports после точного подтверждения `DELETE`.
- Сессия с выполняющейся задачей не удаляется.
- При удалении активной сессии активируется наиболее свежая оставшаяся; если сессий больше нет, создаётся новая пустая CHAT-сессия.
- Отказ от подтверждения не меняет хранилище.

**Массовая очистка:**

- `/delete all` сохраняет активную сессию и все её сообщения, plan state и task reports.
- Удаляются остальные сессии, принадлежащие им task records и orphan task records.
- До первой мутации проверяется отсутствие выполняющихся задач во всех удаляемых сессиях; при наличии хотя бы одной задача массовое удаление отклоняется целиком.
- Требуется отдельный точный token `DELETE ALL`; другой ввод отменяет операцию.

Пользователь подтвердил `443 tests` после restart recovery/single-session deletion и затем `449 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS` после bulk deletion. Ручная проверка `/delete all` подтвердила удаление двух старых сессий, двух task records (в том числе одного orphan), сохранение активной сессии и её восстановление после перезапуска. Сценарий G из первоначального списка ручных проверок отложен до появления GUI.

**Известное ограничение:** сессии и задачи хранятся в двух независимых JSON-файлах. Удаление не является общей транзакцией двух файлов; авария между операциями может оставить orphan records. Они обнаруживаются при старте и могут быть удалены явной командой `/delete all`.

### 8.5. Stage 7.4 — Format evolution and data safety

#### 8.5.1. Stage 7.4.1 — Storage audit (выполнено, 2026-12-24)

**Задача D — итог аудита и фиксация гарантий (выполнено, 2026-12-26).** Итоги аудита хранения зафиксированы в отдельном документе `STORAGE_AUDIT.md` в корне проекта: каталог хранения и имена файлов; schema versions и фактическое поведение миграции; temp file + atomic move/fallback; rollback in-memory state; ограничение «один процесс приложения»; отсутствие общей транзакции двух JSON-файлов; гарантия того, что ошибка чтения не создаёт пустое хранилище; plaintext storage (redaction/encryption отложены в backlog 7.4.3). Подтверждённых production-дефектов не найдено — production-код на этом подэтапе не изменялся; новые тесты не потребовались, поскольку все сценарии аудита уже покрыты существующими детерминированными тестами и не зависят от недетерминированных прав доступа ОС. Повторный полный suite после документационных изменений: 496 tests, 0 failures, 0 errors, 1 skipped, BUILD SUCCESS (Java release 25). Изменения Задачи D — только документация.

Проведён аудит чтения, валидации и записи `JsonSessionRepository` и `JsonTaskRepository` на ветке `feature/persistence-storage-audit`. Production-код не изменялся: подтверждённых дефектов не найдено; гарантии из раздела 8.4 и плана 7.4 подтверждены кодом и тестами. Добавлены адресные тесты, закрывшие пробелы покрытия:

- пустой и whitespace-only storage file (оба хранилища);
- JSON `null` root и неверный root-тип: массив, число, строка;
- отсутствующий и нулевой `schemaVersion` (ранее было покрыто только неподдерживаемое значение 999);
- отсутствующий и null массив `sessions` / `tasks`;
- null-элементы внутри массивов;
- невалидные доменные поля при восстановлении snapshot-ов: UUID, enum (`mode`, `state`, статус plan state, `completionReason`), `Instant`, `Duration`, `Path` workspace, `URI` endpoint, вложенные plan state и execution report — каждый случай отклоняется исключением с именем файла в сообщении и исходной причиной в `cause`;
- директория вместо storage file ("not a regular file");
- сохранение исходного файла при ошибке загрузки: отклонённый snapshot не перезаписывается и не удаляется;
- rollback in-memory state при сбое записи, когда родительский путь storage-файла занят обычным файлом (для sessions; для tasks аналогичный тест уже существовал).

Подтверждённые без изменений существующие гарантии: round-trip полных snapshot-ов, удаление сессии и задач, bulk deletion, restart recovery, миграция tasks v1 → v2, атомарная замена файла через временный файл с `ATOMIC_MOVE` и fallback, откат in-memory state и save ordering при сбое записи, синхронизация методов в пределах экземпляра, запуск `TaskRecoveryService` в `Main` после создания обоих репозиториев.

**Задача B — аудит записи и rollback (выполнено, 2026-12-25).** Write-путь `JsonSessionRepository` и `JsonTaskRepository` проверен построчно и подтверждён детерминированными тестами на `@TempDir`: временный файл создаётся в том же каталоге, что и целевой; сериализация выполняется полностью в temp-файл до замены целевого; `ATOMIC_MOVE` с `REPLACE_EXISTING`, fallback на обычный `REPLACE_EXISTING` только при `AtomicMoveNotSupportedException`; прочие IOException обёртываются в `SessionPersistenceException`/`TaskPersistenceException` с путём файла и исходной причиной и не замалчиваются; `finally` удаляет temp-файл (ошибка очистки логируется как WARNING и не маскирует основную ошибку); `save()`, `deleteById()` и `deleteBySessionId()` восстанавливают in-memory state, `saveOrder` и `nextSaveOrder` при сбое записи; persistence-документы покрывают все компоненты `ChatSession`, `SessionPlanState`, `TaskSnapshot` и `TaskExecutionReport` — молчаливых потерь полей нет. Production-дефектов не найдено; production-код не изменялся. Добавлены 6 адресных тестов (по 3 на репозиторий) без зависимостей от прав ОС, race conditions и моков `Files.move`; детерминированная инжекция ошибки — подмена целевого файла каталогом после первого успешного save. Покрыто: отсутствие `*.tmp`-остатков после успешного save; rollback существующей сессии/задачи при провале atomic replace (прежнее состояние восстановлено, последний успешный snapshot не изменён, целевой путь не уничтожен, последующие save работают); rollback удаления (записи и ordering восстановлены; удаление работает после восстановления пути). Полный suite: 493 tests, 0 failures, 0 errors, 1 skipped; изменения закоммичаны и опубликованы пользователем в ветке `feature/persistence-storage-audit`.

**Повторная верификация (2026-12-26).** Чек-лист Задачи B (write/rollback) сверен с кодом текущего HEAD повторно: подтверждённых production-дефектов не найдено, production-код не менялся. Добавлены два детерминированных bulk-deletion теста с инъекцией отказа через подмену целевого JSON-пути директорией (без моков `Files.move` и без зависимости от прав ОС): `deleteAllExcept` в `JsonSessionRepositoryTest` и `deleteAllExceptSession` в `JsonTaskRepositoryTest`. Оба проверяют: исключение проброшено (не проглочено), in-memory состояние и ordering восстановлены к последнему успешно записанному snapshot, целевой путь не уничтожен, `*.tmp`-остатков нет, а после восстановления пути удаление снова работает и результат виден после рестарта. Полный suite: 495 tests, 0 failures, 0 errors, 1 skipped; `pom.xml` (версия 1.9.4), зависимости и Java release 25 не менялись; commit/push/merge не выполнялись.

Зафиксированные ограничения (код сознательно не менялся):

1. `Files.notExists` возвращает true и когда атрибуты файла нечитаемы из-за прав ОС; такой файл трактуется как отсутствующий. Платформозависимо; тесты, зависящие от прав ОС, не добавляются.
2. Для JSON `null` root сообщение "storage file is empty" неточно по формулировке, но ошибка явная и называет файл.
3. Чтение `tasks.json` v1 выполняется в формате текущего `TaskDocument`; историческая форма v1 из более старых версий приложения не может быть доказана из репозитория (migration-тест понижает версию файла текущего формата).
4. `sessions.json` и `tasks.json` — два независимых файла без общей транзакции; orphan task records обнаруживаются `TaskRecoveryService` при старте и удаляются только явным `/delete all`.
5. Формат рассчитан на один процесс приложения; это не multi-process database.
6. Fallback-перенос при `AtomicMoveNotSupportedException` не юнит-тестируется без мока `Files.move` (создание файловой абстракции ради мока запрещено заданием); гарантия подтверждена только code review: catch ограничен строго этим исключением, прочие IOException не замалчиваются и оборачиваются в persistence-исключение с cause.
7. Восстановление при сбое bulk-удаления выполняется default-методами `SessionRepository`/`TaskRepository` через повторный `save()`, который переназначает `saveOrder`: содержимое согласовано с последним успешно записанным состоянием (подтверждено новыми тестами и сервисными тестами), но метаданные ordering зависят от реализации default-методов, а не от storage-слоя.

8. Обновление формата `tasks.json` из schema v1 в schema v2 является односторонним. После того как новая версия приложения запишет файл в schema v2, старые версии не гарантированно совместимы с таким файлом: v2 содержит значения `INTERRUPTED` (`TaskState` и `CompletionReason`) и текущую структуру документа, которые старые версии не могут распознать. Обратная миграция v2 → v1 не поддерживается; downgrade-совместимость намеренно не обещается. Чтение v1 не переписывает файл — schema v2 записывается только при первом реальном `save` (подтверждено `JsonTaskRepositorySchemaMigrationTest`). Schema version не увеличивалась, поскольку структура persisted JSON фактически не менялась.

**Подподэтап D.1 — точечные документационные исправления итоговой документации аудита (выполнено, 2026-12-26).** Уточнены формулировки `STORAGE_AUDIT.md` и этого журнала по факту реализации записи, без изменения кода: (1) в §4 уточнены гарантии `ATOMIC_MOVE` — остальные параметры (включая `REPLACE_EXISTING`) игнорируются, а результат при уже существующем целевом файле зависит от файловой системы (может заменить или завершиться `IOException`); fallback при `AtomicMoveNotSupportedException` описан как обычный неатомарный `move`, при его ошибке состояние source/target не определено (целевой файл может быть неполным), поэтому абсолютная гарантия сохранности прежнего файла при сбое fallback снята; (2) cleanup временного `*.tmp` описан как best effort (`Files.deleteIfExists` в `finally`; при `IOException` результат не меняется и в лог пишется WARNING — возможен оставшийся `*.tmp`); (3) отдельно учтён конфигурационный `config.json` (`HarnessConfiguration.FILE_NAME`, путь по умолчанию из `AppConfig.dataDirectory()`, переопределение через `HARNESS_CONFIG_FILE`) — это настройки приложения, а не третий repository storage. Production-код и тесты не менялись. Полный Maven suite не перезапускался, поскольку D.1 ограничена документацией; последняя полная проверка — 496 tests / 0 failures / 0 errors / 1 skipped, BUILD SUCCESS (Java release 25) после Задачи D. D.1 не является новым функциональным этапом.

#### 8.5.2. Оставшаяся политика Stage 7.4 (PLANNED)

Элементы 1 и 3 из списка ниже подтверждены Stage 7.4.1 storage audit. Предварительная цель — определить и проверить безопасное обслуживание локальных JSON-данных, не добавляя универсальную инфраструктуру без необходимости; элементы 2, 4 и 5 остаются на согласование.

К обсуждению и реализации относятся:

1. **Форматы и миграции.** Зафиксировать текущие версии `sessions.json` (v1) и `tasks.json` (v2), проверить поддержку legacy `tasks.json` v1 → v2, гарантировать отказ на неизвестной будущей версии без перезаписи исходных данных. Не строить общий migration framework, пока нет реальной второй миграции.
2. **Резервные копии.** Выбрать момент резервирования (в первую очередь перед изменением формата/миграцией), формат имён, число хранимых копий и явный способ восстановления. Не создавать копию на каждое сообщение без необходимости.
3. **Повреждённые данные.** Проверить, что повреждённый JSON не заменяется пустым хранилищем; диагностика должна сообщать файл и возможный безопасный порядок действий. Автоматически откатываться к старой копии без информирования пользователя нельзя.
4. **Retention.** Зафиксировать, что история сессий и task reports не удаляется по таймеру. Очистка остаётся явной (`/delete <id>`, `/delete all`). Отдельно определить ограничение срока/количества резервных копий.
5. **Чувствительные данные.** Документировать, что JSON содержит пользовательские сообщения, запросы, планы, результаты инструментов и пути workspace и хранится в открытом текстовом виде. Значения API keys не сохраняются; blanket redaction произвольного текста не вводить без согласованного списка секретов и оценки риска повреждения полезного контекста. Отдельно решить, нужна ли encryption-at-rest для локального Windows-хранилища.

Критерии приёмки оставшейся политики 7.4 (элементы 2, 4 и 5) будут утверждены до реализации. До этого Stage 7.4 policy не считать начатым. Элементы 2 и 4 образуют подэтап 7.4.2 (PLANNED); элемент 5 (encryption-at-rest/redaction) отложен в backlog 7.4.3 и в текущий этап не входит.

## 9. Следующие этапы

### Stage 8 — Desktop UI на JavaFX 25

Core и Application Layer остаются независимыми от UI. Основное окно включает список сессий, историю сообщений, поле ввода, выбор CHAT/PLAN/AGENT, модель и workspace, подтверждения и отображение task status. Предусмотреть вкладки Plan, Activity, Changes и Build. Длительные LLM-запросы, инструменты и Maven работают вне UI thread; UI только отображает состояние и передаёт действия в Application Layer.

### Stage 9 — Windows packaging и эксплуатационная надёжность

`jpackage` application image и installer; запуск без отдельно настроенного JDK; корректные пользовательские каталоги настроек/логов; диагностика недоступности inference server; проверка обновления конфигурации и persistence; документация установки и эксплуатации.

### Stage 10 — multi-workspace / multi-repository workflows

Поддержка нескольких явно подключённых репозиториев с ролями `READ_ONLY_SOURCE` и `EDITABLE_TARGET`, безопасными границами инструментов, сравнением YAML key paths, preview/diff и применением только согласованных отсутствующих ключей. Секреты и credentials redacted; source остаётся неизменным.

## 10. Порядок работы

1. Разрабатывать небольшими вертикальными этапами с ограниченным scope.
2. Перед изменением кода исследовать актуальные файлы и связи.
3. Сначала согласовать архитектуру и контракты, затем реализацию.
4. После логического этапа пользователь запускает тесты на целевом JDK и передаёт результаты.
5. Не считать задачу завершённой только по отчёту модели: проверять tool trace, diff и фактическое состояние файлов.
6. Пользователь самостоятельно выполняет Git commit, push и merge, если отдельно не согласовано иное.
7. Локальная модель реализует ограниченные задачи; архитектуру, безопасность, API contracts и крупные изменения проверяет человек.
