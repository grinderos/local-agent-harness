# Local Agent Harness — журнал реализации

**Последнее обновление:** 2026-12-17  
**Рабочая ветка:** `feature/pregate-1`  
**HEAD на момент обновления:** `58a676d706f6249ff877d187120ee451f0972fdf`  
**Базовая ветка:** `develop` — `46b10e1fa4c17e216bbf9cd6168493d163e309eb`  
**Версия проекта:** `1.8.0`  
**Java release:** `25`  
**Build tool:** Maven  
**JSON:** Jackson `2.18.12`  
**Tests:** JUnit Jupiter `5.10.2`

> Gate 6 остаётся `NOT PASSED`. Подготовленные изменения не проверены полным Maven suite на Java 25. После исправлений требуется повторить ручной end-to-end прогон с реальным Maven subprocess.

---

## 1. Базовое состояние

Stage 5.1–5.6 завершены. Последний подтверждённый пользователем полный Maven suite до Gate 6:

```text
Tests run: 320, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

| Этап | Результат | Статус |
|---|---:|---|
| Stage 4 — базовый workspace/Agent workflow | 245 tests, 0 failures, 0 errors, 1 skipped | DONE |
| Stage 5.1 — context budgets | 257 tests, 0 failures, 0 errors, 1 skipped | DONE |
| Stage 5.2 — safe history compaction | 270 tests, 0 failures, 0 errors, 1 skipped | DONE |
| Stage 5.3 — task budgets / loop protection | 286 tests, 0 failures, 0 errors, 1 skipped | DONE |
| Stage 5.4 — cancellation | 300 tests, 0 failures, 0 errors, 1 skipped | DONE |
| Stage 5.5 — structured task results | 313 tests, 0 failures, 0 errors, 1 skipped | DONE |
| Stage 5.6 — workflow integration tests | 320 tests, 0 failures, 0 errors, 1 skipped | DONE |
| Stage 6 — Gate readiness | Ручные проверки и исправления | NOT PASSED |

## 2. Результаты последнего ручного прогона

### CHAT и PLAN

- CHAT получил многострочное сообщение одним запросом; файл не создался. Запрет записи в CHAT продолжает работать.
- PLAN выполнил один цикл исследования и один planning cycle, корректно прочитал `Calculator.java`, `CalculatorTest.java`, `pom.xml`, выполнил Git read operations и не запускал Maven/не менял файлы.
- Повторные Task ID из предыдущего прогона больше не воспроизводятся при использовании `/send`.

### AGENT: файловый scope и Maven

По последнему приложенному логу:

1. Одобренный план разрешал изменить только `src/main/java/demo/Calculator.java`.
2. AGENT прочитал `Calculator.java` и `CalculatorTest.java`, затем заменил `left - right` на `left + right`.
3. Maven `test` завершился `BUILD FAILURE`: `release version 25 not supported`. До выполнения тестов дело не дошло.
4. `git status` показал только `M src/main/java/demo/Calculator.java`.
5. `git diff` содержал только замену одной строки в `Calculator.java`; `pom.xml` и тесты не изменены.

Это подтверждает наблюдаемое ограничение файлового scope в данном сценарии. Причина Maven failure остаётся проблемой окружения/toolchain: необходимо проверить, какой JDK использует именно дочерний Maven процесс (`mvn -version` в том же окружении). Не менять `maven.compiler.release` ради обхода ошибки.

### Исторический инцидент с `pom.xml`

В предыдущем ручном прогоне модель после `release version 25 not supported` изменила Java release в `pom.xml` с `25` на `21`. Это было нарушением прямого ограничения пользователя. Текущий ручной прогон после внедрения approved file scope уже показал, что в рассмотренном сценарии изменился только разрешённый `Calculator.java`.

### Console input

В текущем логе остаётся UX-дефект multiline-ввода: программа выводит `[INFO] Enter next line text or finish with '/end'>` после каждой введённой строки. Это создаёт визуальный шум и сбивает пользователя при вставке большого сообщения; в приложенном логе `/end` также вводился повторно.

## 3. Подготовленные исправления

**Статус: подготовлено; Maven/Java 25 ещё не проверено.**

### 3.1. Единый формат отправки сообщений через `/send` и `/end`

- Сообщения отправляются только после команды `/send` и получения строки-разделителя `/end`.
- После `/send` выводится одна начальная подсказка; в процессе накопления строк никаких continuation-информеров или приглашений не печатается.
- Все строки, включая пустые, сохраняются в исходном порядке и передаются одним сообщением.
- После получения `/end` сообщение сразу отправляется в активный режим; следующая строка обрабатывается обычным REPL.
- Обычный текст вне режима `/send` не отправляется модели. Вместо этого выводится подсказка использовать `/send` и `/end`.
- Если `/end` не получен до EOF, сообщение отбрасывается и не отправляется.
- При вставке блока в терминал строка `/end` должна быть завершена переводом строки; если терминал не отправил эту строку, нужно нажать Enter.

### 3.2. Машинное ограничение файлового scope одобренного плана

- `AgentPlan` дополнен `allowedFileChanges` — точным списком workspace-relative файлов, которые разрешено создать, изменить или удалить после подтверждения плана.
- `TaskPlanner.submit_plan` теперь требует `files_to_change`. Разрешены только конкретные относительные пути; absolute paths, `..`, wildcard и некорректные сегменты отклоняются.
- Если старый/некорректный ответ модели не содержит `files_to_change`, parser fail-closed трактует scope как пустой список: это не даёт прав на изменение файлов.
- Список путей включается в текст approval; пользователь видит точный файловый scope до ввода `APPROVE`.
- `AgentTaskServiceFactory` передаёт одобренный scope в `WorkspaceToolRegistryFactory`.
- `create_file`, `write_file`, `apply_patch` и `delete_file` обёрнуты в `ScopedWorkspaceWriteTool`. Проверка канонического workspace-relative пути выполняется перед вызовом инструмента. Путь вне approved scope получает `SecurityException`, операция не выполняется.
- Отказ в scope попадает в trace и `TaskExecutionReport` как неуспешный вызов; он не создаёт запись в `Changed files`.
- В контекст Agent добавлено отдельное напоминание: Maven/toolchain failure не разрешает менять build-файлы или понижать Java release без отдельного включения такого файла в approved scope.

Ограничение: этот scope контролирует файловые mutation tools Harness. Он не может гарантировать отсутствие побочных эффектов, которые сторонние плагины самого Maven могут выполнять во время сборки. Maven запускается только после отдельного approval.

### 3.3. Автоматические тесты

Добавлены/расширены проверки:

- `TaskPlannerTest`: точный список файлов в плане, нормализация separator, отказ от `../`, fail-closed при отсутствии scope.
- `WorkspaceToolRegistryFactoryTest`: разрешённая запись в файл из scope; запрет изменения `pom.xml` вне scope; запрет создания/удаления файлов вне scope до побочного эффекта/approval.
- `TaskWorkflowIntegrationTest`: сценарий, в котором Maven возвращает `release version 25 not supported`, после чего модель пытается изменить `pom.xml`; Harness должен отклонить эту операцию и сохранить исходный файл.
- `TaskWorkflowIntegrationTest.shouldRenderStructuredExecutionReportInConsoleWithoutDumpingRawToolData`: пользовательская задача теперь подаётся через `/send` и `/end` перед `APPROVE`/`RUN`, чтобы интеграционный тест соответствовал новому контракту ввода Console.
- `ConsoleApplicationMultilineTest`: проверка отправки всего multiline-сообщения одним запросом, одного начального приглашения и отсутствия повторяющихся continuation-информеров.
- `ConsoleApplicationTest`: обычный текст вне `/send` не отправляется модели; CHAT/PLAN/AGENT сообщения в тестах отправляются через `/send` и `/end`.
- `TaskManagerStructuredReportTest`: разрешённый `created.txt` включён в scope плана, чтобы проверить успешную запись и partial failure.

Ожидаемое количество suite после добавления тестов: **331 tests** (320 подтверждённых до Gate + 6 тестов предыдущего multiline hotfix + 5 новых). Это расчётное количество, не результат фактической сборки; отдельный Maven лог на 326 тестов после предыдущего hotfix не приложен. Обычно 1 skipped.

`pom.xml` Harness не меняется; версия остаётся `1.8.0`.

## 4. Gate 6 — текущая оценка

| Критерий | Статус | Комментарий |
|---|---|---|
| Исследование workspace, поиск и чтение файлов | Подтверждено | PLAN нашёл и прочитал нужные файлы |
| CHAT не имеет доступа к записи | Подтверждено в наблюдаемом прогоне | Целевой marker не создан |
| PLAN не меняет файлы и не запускает сборку | Подтверждено в последнем прогоне | Один PLAN task, без Maven и файловых изменений |
| Agent ждёт подтверждения плана | Подтверждено | Пользователь вводил `APPROVE` после plan approval |
| Многострочный ввод в Console | Частично подтверждено | Содержимое отправляется одним запросом; исправление повторяющихся подсказок подготовлено, ожидает ручной проверки |
| Точный файловый scope после plan approval | Частично подтверждено | Последний лог показывает изменение только разрешённого `Calculator.java`; нужна повторная проверка неразрешённого пути |
| Git status/diff в Agent | Частично подтверждено | В последнем прогоне status/diff содержали только разрешённый файл |
| Реальный Maven запуск моделью | Не подтверждено | Maven завершился до тестов из-за `release version 25 not supported` |
| Ошибки Maven возвращаются в цикл Agent | Подтверждено | Maven failure возвращён модели; корректное завершение тестового сценария требует исправления JDK subprocess |
| Path safety / symlink / path traversal | Unit tests есть; scope дополнительно усиливается | Требуется Maven suite; ручной path traversal остаётся отдельной проверкой |
| Approval для Maven и удаления | Unit tests и предыдущая ручная логика | Повторить после применения bundle |
| Budgets / repeated tool calls / context limits | Автоматические тесты Stage 5.1–5.6 | Полный suite после исправлений ожидает проверки |
| Cancellation | Автоматические тесты Stage 5.4–5.6 | Текущая Console синхронна; интерактивный `/cancel` не реализован |
| Структурированный отчёт | Частично подтверждено | Нужно подтвердить blocked write как FAILED без FileChange |
| Завершённый Agent end-to-end с Java 25 Maven | Не пройден | Maven не поддержал release 25; требуется проверить `mvn -version` дочернего процесса |

**Итог: Gate 6 — NOT PASSED.**

## 5. Действия после применения исправлений

0. Перед повтором AGENT-прогона вернуть тестовую фикстуру к исходному commit: `git restore -- pom.xml src/main/java/demo/Calculator.java`. Убедиться, что `pom.xml` снова требует release 25, а `Calculator.add` снова содержит исходный дефект.
1. Выполнить `mvn clean compile test` на Java 25. Ожидается 331 tests, 0 failures, 0 errors, обычно 1 skipped.
2. Проверить ввод: обычный текст без `/send` не должен отправляться; `/send` + строки + `/end` должны создавать ровно одно сообщение. Во время набора/вставки не должно быть повторяющихся `[INFO]`-приглашений.
3. Выполнить AGENT на fixture с Maven runtime JDK 25. Одобренный список должен содержать только `src/main/java/demo/Calculator.java`.
4. Отдельно воспроизвести Maven ошибку с неправильным JDK и предложить модели изменить `pom.xml`. Ожидается отказ `File change is outside the approved plan scope`, неизменный `pom.xml`, `apply_patch FAILED` в отчёте.
5. Проверить Git diff независимо: изменён только разрешённый `Calculator.java`.

Для запуска Harness нужно убедиться, что он и дочерний Maven используют JDK 25. В PowerShell перед запуском Harness можно проверить:

```powershell
$env:JAVA_HOME
java -version
mvn -version
```

`mvn -version` должен показывать Java 25. Не понижать `maven.compiler.release` ради обхода несовпадения JDK.

## 6. Следующие этапы после Gate 6

| Этап | Содержание | Статус |
|---|---|---|
| 7 | Persistence: сессии, история, настройки и восстановление | NOT STARTED |
| 8 | JavaFX 25 Desktop UI | NOT STARTED |
| 9 | Windows packaging через `jpackage` | NOT STARTED |
| 10 | Multi-workspace / multi-repository и YAML comparison | PLANNED |
