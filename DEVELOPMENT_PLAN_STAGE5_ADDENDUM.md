# Addendum — Stage 5: единый ConsoleInput и Approval timeout

**Рабочая ветка:** `feature/console-upgrade`  
**Базовый HEAD:** `dc9eb496e6ef1ac916686d3eb244bb1352a6ab84`  
**Статус реализации:** PREPARED — ожидается Maven/JDK 25 и ручная проверка пользователя.

## 1. Цель

Устранить независимое чтение одного stdin несколькими Console-компонентами и обеспечить конечное ожидание пользовательского approval. Timeout не должен оставлять второй активный reader, который впоследствии перехватит строку REPL.

## 2. Архитектурное решение

`ConsoleInput` — единственный владелец физического чтения:

1. Создаётся один экземпляр `ConsoleInput(System.in)` в `Main`.
2. Один выделенный daemon reader читает строки и складывает события в общую FIFO-очередь.
3. `ConsoleApplication` читает обычные команды и multiline сообщения только через `ConsoleInput.readLine()`.
4. `ConsoleApprovalHandler` читает подтверждение только через `ConsoleInput.readApprovalLine(timeout, cancellationToken)`.
5. Когда approval активен, он получает приоритет над обычным чтением, уже ожидающим строку. После завершения approval обычный REPL продолжает читать очередь.
6. Если строка физически поступила после approval deadline, она не принимается как подтверждение и остаётся в очереди для обычного REPL.
7. Одновременно допускается только один обычный consumer и один approval read; конкурентные approval requests отклоняются как ошибка использования.

`ConsoleApprovalHandler.DEFAULT_APPROVAL_TIMEOUT` — 10 минут. Любой результат кроме точного operation-specific confirmation token означает отказ. EOF также отклоняет операцию. `CancellationToken` будит ожидающий approval, а `TaskBudgetApprovalHandler` сохраняет прежнюю паузу active task budget.

Production bootstrap использует `ConsoleInput` непосредственно. Deprecated `Scanner` compatibility constructors сохраняются только для существующих тестов/внешних callers и получают один общий `ConsoleInput` на один Scanner.

## 3. Что не входит в Stage 5

Stage 5 не превращает консоль в многозадачный интерактивный чат и не разрешает добавлять user messages в Agent во время выполнения. Наличие фонового stdin reader само по себе этого не обеспечивает.

Будущий task steering требует:

- асинхронного запуска Agent task, чтобы frontend не блокировался на `sendMessage`;
- отдельного task-scoped inbox/command API;
- хранения входящего сообщения до безопасной точки между завершёнными assistant/tool-call циклами;
- добавления сообщения в текущий рабочий transcript до следующего model request, но не посреди незаконченной tool-call sequence;
- фиксации steering messages в task history и соблюдения context budget;
- UI для различения обычного сообщения, команды отмены и approval.

Для Desktop GUI такое взаимодействие будет естественнее. Оно должно проектироваться отдельно на уровне Application Layer и не должно добавлять JavaFX-зависимости в Agent Core.

## 4. Изменяемые файлы

**Production:**

- `src/main/java/harness/console/ConsoleInput.java` — новый общий reader/queue и bounded approval read.
- `src/main/java/harness/console/ConsoleApplication.java` — обычный REPL и multiline input читаются через ConsoleInput.
- `src/main/java/harness/console/approval/ConsoleApprovalHandler.java` — 10-минутный timeout и cancellation-aware approval.
- `src/main/java/harness/Main.java` — создание одного ConsoleInput и передача его двум Console-компонентам.

**Tests:**

- `src/test/java/harness/console/ConsoleInputTest.java` — FIFO, timeout, line preservation, priority.
- `src/test/java/harness/console/approval/ConsoleApprovalHandlerTest.java` — exact token, EOF, timeout, cancellation, default timeout.

Legacy tests continue to compile through deprecated Scanner constructors. No production service/Core API is changed.

## 5. Автоматические acceptance criteria

- Порядок строк сохраняется при последовательном чтении обычного ввода и approval.
- При approval активный REPL reader не может забрать строку подтверждения раньше approval consumer.
- Timeout даёт `TIMED_OUT`, операция отклоняется, поздняя строка остаётся доступной normal REPL.
- EOF до подтверждения отклоняет операцию.
- Только точный confirmation token разрешает операцию.
- Отмена task cancellation token пробуждает ожидающий approval и не поглощает следующую строку.
- По умолчанию timeout равен ровно 10 минутам.
- Существующие console multiline, PLAN/AGENT approval и end-to-end integration tests продолжают проходить.

Ожидаемое количество suite — 379 тестов, 0 failures/errors и прежний 1 skipped, если никаких дополнительных тестов/изменений в базовой ветке нет. Это только оценка до локального Maven.

## 6. Ручная проверка

1. Обычный CHAT: `/send`, многострочное сообщение, `/end`, затем `/help` — сообщение и следующая команда обрабатываются в правильном порядке.
2. AGENT: запросить план, подтвердить `APPROVE`; убедиться, что следующий approval (например, `RUN`) получает свою строку, а остаток ввода не теряется.
3. Timeout: создать запрос approval и не вводить подтверждение до истечения 10 минут. Операция должна быть отклонена. После возврата к prompt ввести `/help`; команда должна выполниться, а не попасть в старый approval.
4. Отказ: ввести неправильный токен — операция не выполняется.
5. EOF: закрытие stdin до подтверждения отклоняет операцию без зависания.

## 7. Проверка пользователя

Запустить в Windows/Java 25:

```powershell
mvn clean compile test
```

Stage 5 остаётся PREPARED, пока пользователь не подтвердит успешный Maven suite и сценарии ввода/approval. `pom.xml`, версии и зависимости не менялись.
