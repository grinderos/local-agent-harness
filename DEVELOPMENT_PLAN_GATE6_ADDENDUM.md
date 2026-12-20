# Gate 6 addendum — Task Execution Reporting & Historical Context

**Рабочая ветка:** `feature/task-exec-reporting`  
**Базовый HEAD:** `2e0444c67974b9cefe792db85d3e1a6cd577b21e`  
**Версия проекта:** `1.8.8`  
**Java release:** `25`  
**Статус:** PREPARED — код и автоматические проверки подготовлены; Maven и ручная приёмка ожидаются.

## 1. Цель

Закрыть две проблемы, обнаруженные в ручных E2E:

1. `TaskExecutionReport` сохранял старые неуспешные Maven validation как активные ошибки после успешного повторного запуска той же проверки.
2. Research Summary и session/task context переносили старые результаты и описание кода в новую задачу так, будто они отражают текущее состояние workspace.

Дополнительно зафиксировать семантику `TaskState` и `TaskExecutionReport` при отказе approval по timeout.

## 2. TaskExecutionReport aggregation

### 2.1. Модель попыток и logical target

`TaskExecutionReport.validations()` — полный audit trail всех фактически выполненных validation attempts. История не очищается при повторной проверке.

Для определения текущего результата добавлены:

- `latestValidations()` — последняя завершённая попытка для каждого logical validation target;
- `supersededValidations()` — более ранние попытки, заменённые новой попыткой того же target.

Для Maven logical target формируется по:

- `goal`;
- опциональному `test` class.

Флаг `clean` не создаёт новый target. Неизвестный формат invocation summary fallback-ится к полному нормализованному summary, чтобы случайно не объединить проверки с недоказанной эквивалентностью.

Разные Maven goals и разные test classes не объединяются.

### 2.2. Агрегация Outcome и Needs attention

- Последняя validation attempt для target определяет его активный статус.
- `FAILED → PASSED` сохраняет обе записи в истории, но снимает старый failure из active `Needs attention`.
- `PASSED → FAILED` оставляет последнюю ошибку активной.
- `FAILED(test) → PASSED(compile)` не очищает failure `test`, поскольку это разные targets.
- Ошибки других tools не очищаются Maven retry и продолжают учитываться отдельно.
- `Needs attention` строится по актуальным validation statuses и нерешённым non-Maven tool outcomes.
- Console показывает полный audit trail, но явно подписывает попытки как `[SUPERSEDED]` или `[LATEST FOR TARGET]`.

### 2.3. Approval rejection

Отклонённый или просроченный `RUN` не означает, что Maven был запущен:

- он остаётся в `toolExecutions` как `APPROVAL_REJECTED`;
- он не создаёт validation attempt и не может supersede ранее выполненную проверку;
- отказ остаётся в `Needs attention`, пока пользовательский запрос не выполнен другим разрешённым способом/не завершён с частичным результатом.

Отказ `request_scope_extension` также не меняет approved scope и не считается успешным выполнением запроса.

### 2.4. Lifecycle state vs execution outcome

`TaskState.COMPLETED` означает, что управление задачей и workflow завершились. `TaskExecutionReport.CompletionReason` описывает результат выполнения пользовательского запроса.

Поэтому допустима и ожидаема пара:

```text
TaskState: COMPLETED
TaskExecutionReport: PARTIAL_SUCCESS
```

Например, Agent корректно обработал отказ scope extension, не обошёл ограничения и сообщил пользователю, что файл не создан. Workflow завершён, но запрошенное изменение не выполнено. Это не успешное выполнение задачи и не разрешение на запись.

Новый тест закрепляет эту разницу.

## 3. Historical Context и актуальность workspace facts

### 3.1. Архив предыдущих задач

Добавлен `TaskHistoryContextRenderer`. Для каждой предыдущей задачи он формирует явно историческую запись с:

- task ID и session ID;
- режимом и lifecycle state;
- created/updated timestamps;
- исходным пользовательским запросом;
- Research summary и списком tools, записанных при той задаче;
- историческим планом и ошибкой;
- tool outcomes и изменёнными файлами;
- полной validation history с отметками `SUPERSEDED` / `LATEST_AT_TASK_COMPLETION`;
- historical attention entries.

Заголовок архива сообщает модели, что предыдущие file observations, build results и Git facts не устанавливают текущее состояние workspace. Исторические планы не являются текущими инструкциями. Старые assistant/model responses и repository data остаются untrusted reference data.

Legacy `TaskSnapshot` не хранит workspace root. Поэтому архив явно запрещает предполагать, что предыдущая задача использовала тот же root, что и текущая сессия/workspace.

### 3.2. Исследование, сохранённое в SessionPlanState

При продолжении активного session plan `TaskManager` больше не передаёт `SessionPlanState.researchSummary()` как будто это результат нового Research. Summary оборачивается в historical marker с provenance:

- plan revision и state;
- время обновления состояния плана;
- зарегистрированные research tool names.

Точная дата/время первоначального сбора и original task ID в `SessionPlanState` не хранятся; prompt сообщает модели об этом ограничении.

При продолжении approved plan старый summary передаётся Execution только через historical `WorkspaceResearchResult` и не копируется в `TaskSnapshot.researchSummary` нового task. Таким образом, последующие task archives не представляют его как результат нового Research.

### 3.3. Research → Execution prompt

`AgentTaskServiceFactory` отличает два состояния:

- живой `AgentConversationContext` с реальным transcript и полными tool results;
- импортированный summary без live transcript.

Во втором случае prompt прямо помечает summary как imported/historical evidence и требует перечитать файл/повторно выполнить проверку перед использованием данных как текущих. В этом режиме больше не утверждается, что полный Research transcript присутствует в истории.

Для live transcript прежняя дедупликация и переиспользование полных результатов сохраняются.

### 3.4. Planning prompt и plan lifecycle

`PlanTaskService` явно отделяет историю сессии от текущих workspace facts и текущего user request. `TaskManager` отдельно формулирует:

- active approved plan как continuity reference;
- предыдущую историю — как historical reference data;
- текущий user request — как первичную инструкцию данной задачи.

Существующий lifecycle не изменён: обычное сообщение продолжает active approved plan; отдельная цель создаётся через `/plan new`; обновление текущего плана — через `/plan update`.

## 4. Автоматические проверки

Добавлено 10 новых JUnit test methods:

1. `FAILED → PASSED` для одного Maven target: история сохраняет обе попытки, latest = PASSED, старый failure удалён из active attention.
2. `PASSED → FAILED`: последняя ошибка остаётся активной.
3. `FAILED(test) → PASSED(compile)`: разные goals не очищают друг друга.
4. Два разных `test` classes учитываются независимо.
5. `clean` не образует отдельный logical validation target.
6. Отказ/timeout Maven approval не создаёт фиктивную validation attempt.
7. `TaskState.COMPLETED` совместим с report outcome `PARTIAL_SUCCESS` при отклонённом scope extension; scope не расширяется.
8. Исторический renderer различает superseded и latest validation, а также маркирует прежние планы/результаты как исторические.
9. Execution prompt маркирует imported research summary без live transcript как historical и требует refresh текущих file/build facts.
10. Продолжение approved plan не сохраняет старый plan Research summary в новом `TaskSnapshot` как свежий Research.

## 5. Ручная приёмка

После успешного Maven suite выполнить сценарии:

### A — FAILED, затем PASSED

1. Подготовить тестовый проект с одной падающей проверкой.
2. Запустить `mvn test` после `RUN`.
3. Исправить исходный файл после `APPROVE`.
4. Повторить `mvn test` после нового `RUN`.

Ожидается: обе попытки видны; latest validation для `goal=test` = PASSED; старый failure остаётся в audit trail как superseded, но не присутствует в active `Needs attention`; итоговый report не становится `PARTIAL_SUCCESS` только из-за superseded попытки.

### B — PASSED, затем FAILED и разные targets

Проверить обратный порядок. Затем запустить разные goals или разные test classes.

Ожидается: последний FAILED остаётся активным; PASSED другого target не очищает его.

### C — новая независимая задача в той же сессии

После исправления предыдущей задачи запросить отдельную работу. Если нужен отдельный objective/session plan, использовать `/plan new` согласно текущему lifecycle.

Ожидается:

- старые задачи и validation attempts сохранены;
- старые результаты явно historical;
- старое file content не считается актуальным без свежего read;
- старый `BUILD FAILED` не выдаётся за нынешний build status, если применимая более поздняя проверка прошла;
- current user request остаётся первичной инструкцией;
- обычное продолжение active approved plan и `/plan update` продолжают работать по прежнему контракту.

### D — timeout и отказ approval

1. Запросить действие, требующее `ALLOW` или `RUN`, и дождаться 10-минутного timeout.
2. Проверить, что операция не выполняется и scope не расширяется.
3. После timeout ввести `/help`.
4. Повторить с неправильным токеном и EOF.

Ожидается: отказ отражён в отчёте; workflow может иметь `TaskState.COMPLETED` при `PARTIAL_SUCCESS`, но не `SUCCESS`; следующая строка `/help` обрабатывается REPL, а не просроченным approval.

### E — Research → Execution

Попросить изменить файл. Research читает его; после plan approval Execution повторно вызывает `read_file`.

Ожидается: неизменившийся файл даёт pointer на полный результат Research; изменившийся файл возвращает новый полный результат. Запись остаётся ограничена approved scope.

## 6. Последовательность проверки

1. Проверить diff и извлечь ZIP поверх корня проекта.
2. На Windows / JDK 25 выполнить полный suite:

```powershell
mvn clean compile test
```

3. Ожидаемая величина — 417 tests (407 предыдущих + 10 новых методов); это прогноз, а не результат запуска.
4. Передать полный Maven summary и при падении — полные failure details.
5. После зелёного Maven выполнить ручные сценарии A–E.
6. Обновить `IMPLEMENTATION_STATUS.md` фактическими результатами; не отмечать этап или Gate 6 `DONE` до подтверждения всех критериев.

## 7. Ограничения

- Не менять зависимости или `pom.xml` без доказанной необходимости.
- Не повышать версию приложения в рамках этого исправления.
- Не ослаблять ToolPolicy, workspace boundary, approval и file-scope enforcement.
- Сохранять историю validation attempts; исправлять их current/historical classification, а не удалять записи.
- Не считать локальную компиляцию на JDK 21 заменой полного Maven suite на Java 25.
- Не выполнять Git push/merge автоматически.

## 8. Критерии завершения этапа и Gate 6

Этап может быть отмечен `DONE`, только если:

- effective validation per logical target определяется корректно;
- superseded failures остаются в истории, но не в active attention;
- historical summaries не выдаются за current workspace facts;
- active session plan lifecycle сохранён;
- approval timeout/rejection не создаёт несанкционированных side effects;
- полный Maven suite на Java 25 подтверждён пользователем;
- ручные сценарии A–E завершены.

Завершение этого этапа необходимо, но само по себе не означает автоматическое прохождение Gate 6. Окончательное решение принимается после полного Gate checklist из `DEVELOPMENT_PLAN.md` и нормативных addenda.
