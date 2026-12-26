# STORAGE_AUDIT.md — аудит JSON-хранилищ (Stage 7.4.1)

**Проект:** local-agent-harness, версия `1.9.4` (Java release 25)
**Ветка:** `feature/persistence-storage-audit`
**Дата:** 2026-12-26
**Область:** `JsonSessionRepository`, `JsonTaskRepository`, исключения persistence и их связка с Application Layer (`AppConfig`, `Main`, `SessionDeletionService`, `TaskRecoveryService`).
**Итог:** аудит выполнен; подтверждённых production-дефектов не найдено; production-код на этом подэтапе не изменялся.

> Размещение: документ лежит в корне проекта по текущему решению; вопрос переноса в структуру каталогов (`docs/`) отложен и будет решён отдельно.

## 1. Каталог хранения и имена файлов

- Каталог данных — `AppConfig.dataDirectory()`; путь всегда абсолютный и нормализованный.
- Default: `${user.home}/.local-agent-harness`; если `user.home` недоступен — fallback `.` (текущий каталог).
- Переопределение: переменная окружения `HARNESS_DATA_DIR`. Относительный путь резолвится от working directory.
- Хранилища репозиториев — два независимых файла: `sessions.json` (сессии) и `tasks.json` (история/отчёты задач). Имена задаются при построении репозиториев в `Main` из `AppConfig.dataDirectory()`.
- Отдельно в том же каталоге лежит конфигурационный `config.json` (`HarnessConfiguration.FILE_NAME`) — файл настроек приложения (`Context`/`Calibration`), а не хранилище сессий или задач; это не третий repository storage. По умолчанию он загружается из `AppConfig.dataDirectory()`; альтернативный путь задаётся переменной окружения `HARNESS_CONFIG_FILE`.
- Файлы хранилищ появляются после первого реального `save` (отсутствующий файл — штатное состояние первого запуска). Прочих файлов repository storage нет; временные `*.tmp` удаляются после записи на best-effort основе (см. §4).

## 2. Чтение и валидация: ошибка чтения не создаёт пустое хранилище

Каждый репозиторий загружает файл в конструкторе (`load()`):

- файл отсутствует (`Files.notExists`) → пустое хранилище;
- наличие файла определить нельзя (`!Files.exists` после проверки `notExists`) или путь не является обычным файлом → явный `Session/TaskPersistenceException` / `TaskPersistenceException`;
- некорректный JSON, пустой/whitespace-only файл, JSON `null` root, отсутствие массива `sessions`/`tasks`, `null`-элементы, дублирующиеся идентификаторы, неподдерживаемая schema version → явное `Session/TaskPersistenceException` / `TaskPersistenceException`; parse/IO-ошибки оборачиваются с cause.

Вывод: ни одна ошибка чтения не молча заменяется пустым хранилищем — приложение падает fail-fast при старте, данные не затираются.

## 3. Schema versions и фактическое поведение миграции

- `sessions.json`: `CURRENT_SCHEMA_VERSION = 1`; поддерживается только версия 1.
- `tasks.json`: `LEGACY_SCHEMA_VERSION = 1`, `CURRENT_SCHEMA_VERSION = 2` — текущая версия записи.
- Чтение v2 — штатное; чтение v1 поддерживается и маппится в текущую доменную модель.
- Миграция односторонняя и ленивая: чтение файла v1 само по себе не переписывает его; версия 2 будет записана при следующем реальном `save`/удалении, потому что `persist()` вызывается только из операций записи. Существующие данные не удаляются и не переписываются «ради миграции».
- Downgrade-совместимость не гарантируется: после записи v2 прежняя версия приложения не сможет прочитать `tasks.json`. Зафиксировано аудитом и тестами schema migration.

## 4. Запись: temp file + atomic move/fallback

Последовательность `persist()` (одинакова в обоих репозиториях):

1. `Files.createDirectories(parent)` — каталог создаётся при необходимости.
2. `Files.createTempFile(parent, prefix, ".tmp")` — временный файл в том же каталоге (гарантия перемещения внутри одной ФС).
3. Сериализация полного snapshot (`ObjectMapper`, `INDENT_OUTPUT`).
4. `Files.move(temp, target, ATOMIC_MOVE, REPLACE_EXISTING)` — попытка атомарного перемещения. Согласно Java NIO API, при `ATOMIC_MOVE` остальные параметры (включая `REPLACE_EXISTING`) игнорируются; если целевой файл уже существует, результат зависит от реализации файловой системы: она может заменить его либо завершить операцию с `IOException`.
5. При `AtomicMoveNotSupportedException` — fallback на обычный (неатомарный) `Files.move(temp, target, REPLACE_EXISTING)`.
6. Cleanup временного файла выполняется в `finally` на best-effort основе: вызывается `Files.deleteIfExists`; если удаление завершается `IOException`, результат основной операции не меняется, а в лог записывается WARNING — возможен оставшийся `*.tmp`. Абсолютной гарантии удалённости временного файла нет.

Полная сериализация во временный файл до попытки move защищает прежний целевой файл только от ошибок, возникших до начала самого move. При ошибке неатомарного fallback состояние исходного и целевого файлов спецификацией не определено: целевой файл может оказаться неполным, поэтому сохранение прежней версии при сбое fallback не гарантируется. Crash во время сериализации прежний целевой файл не повреждает; crash во время самого move/подпадает под описанную неопределённость.

## 5. Rollback in-memory state

- `save`, `deleteById` (sessions), `deleteBySessionId` и bulk-удаления (tasks) до `persist()` снимают снимок затронутого состояния: записи, `saveOrder`, `nextSaveOrder`.
- При `RuntimeException` из persistence снимок восстанавливается (`restore`), исключение пробрасывается — in-memory state не рассогласован с файлом.
- Ограничение: откат на уровне Application Layer (`SessionDeletionService` восстанавливает сессию через повторный `save()`) переназначает `saveOrder` — запись уходит в конец порядка. Приемлемо: порядок влияет только на tie-breaker сортировки `findAll`.
- После загрузки из файла saveOrder продолжается от числа загруженных записей без коллизий (проверено аудитом и тестами).

## 6. Один процесс приложения

- Все методы репозиториев `synchronized` в пределах одного экземпляра — потокобезопасно внутри одного процесса.
- Формат рассчитан на один процесс приложения: это не multi-process database. Блокировок файла (`FileLock`) нет; два одновременно запущенных экземпляра Harness не видят изменений друг друга, а последний записавший полностью замещает файл.

## 7. Отсутствие общей транзакции двух JSON-файлов

- `sessions.json` и `tasks.json` записываются независимо; двухфазного commit нет.
- `SessionDeletionService` сначала удаляет сессию, затем task history; при сбое удаления task history сессия восстанавливается через `save()` — компенсационный rollback, а не транзакция.
- Аварийное завершение между двумя записями может оставить orphan task records (задачи с `sessionId`, которого нет среди сессий). Они не удаляются автоматически: `TaskRecoveryService` при старте помечает non-terminal задачи `INTERRUPTED`, orphan records сохраняет и рапортует в лог (WARNING). Очистка — только явная (`/delete all` или удаление сессии).
- Это сознательное принятое ограничение JSON-формата, зафиксированное в плане 7.4; в область 7.4.1 не входит.

## 8. Восстановление при старте

- `Main` строит пути репозиториев из `AppConfig.dataDirectory()` и сразу после создания репозиториев запускает `TaskRecoveryService`.
- Non-terminal задачи помечаются `INTERRUPTED` (crash приравнивается к прерыванию); terminal-состояния сохраняются как есть.
- Orphan records сохраняются (не удаляются) и сообщаются в лог.

## 9. Plaintext storage (отложено в backlog 7.4.3)

- JSON-файлы хранятся в открытом виде: пользовательские сообщения, запросы, планы, результаты инструментов, пути workspace.
- Redaction и encryption-at-rest отсутствуют — это сознательно отложено в backlog 7.4.3 (Stage 7.4.3) и не входит в текущий этап.
- Значения API keys не сохраняются: в `ModelSettings`/`ModelSettingsDocument` хранится только имя переменной окружения (`apiKeyEnvironmentVariable`).
- Blanket redaction произвольного текста не вводится без согласованного списка секретов и оценки риска повреждения полезного контекста.

## 10. Выводы аудита

- Подтверждённых production-дефектов не найдено. Сценарии чтения/валидации/записи/schema из задания 7.4.1 (пункты 1–11 исходного состояния) сверены с кодом на HEAD и подтверждены тестами; расхождений с заявленным списком гарантий не обнаружено.
- Production-код (`JsonSessionRepository`, `JsonTaskRepository`, `Session/TaskPersistenceException`, `AppConfig`, `Main`, сервисы) в Задаче D не изменялся.
- Новые тесты не потребовались: все сценарии аудита уже покрыты существующими детерминированными тестами (round-trip, single/bulk deletion, recovery, schema migration v1→v2, отказ на некорректных файлах, пустые/whitespace-only файлы, `null` root/элементы, дубли ids, неподдерживаемая версия) и не зависят от недетерминированных прав доступа ОС.
- Существующие session/task data не удаляются и не переписываются ради миграции.
- Полный suite после документационных изменений: `mvn clean test` — 496 tests, 0 failures, 0 errors, 1 skipped (предсуществующий `DeleteFileToolTest` вне persistence), BUILD SUCCESS, Java release 25.

## 11. Известные ограничения (зафиксированы, не дефекты)

1. Один процесс приложения; блокировок файла нет.
2. Нет общей транзакции двух файлов; orphan records после crash рапортует `TaskRecoveryService`, очистка только явная.
3. Миграция `tasks.json` v1→v2 односторонняя; downgrade не гарантируется.
4. `Files.notExists` при нечитаемых атрибутах ОС трактует файл как отсутствующий; тесты, зависящие от прав ОС, намеренно не добавляются.
5. Сообщение «storage file is empty» для JSON `null` root неточно по формулировке, но ошибка явная.
6. Невалидные доменные поля внутри валидной JSON-структуры (некорректные UUID/Instant/enum) падают raw-исключением маппинга — fail-fast; поведение закреплено тестами.
7. Rollback `SessionDeletionService` через повторный `save` переназначает saveOrder.
8. Plaintext без redaction/encryption → backlog 7.4.3.

## 12. Ссылки

- Тесты: `src/test/java/harness/persistence/session/` (`JsonSessionRepositoryTest`, `…ActivationTest`, `…BulkDeletionTest`, `InMemorySessionRepositoryTest`), `src/test/java/harness/persistence/task/` (`JsonTaskRepositoryTest`, `…SchemaMigrationTest`, `…SessionDeletionTest`, `…BulkDeletionTest`, `InMemoryTaskRepositoryTest`).
- `IMPLEMENTATION_STATUS.md`, раздел 8.5.1; `DEVELOPMENT_PLAN.md`, Stage 7.4.