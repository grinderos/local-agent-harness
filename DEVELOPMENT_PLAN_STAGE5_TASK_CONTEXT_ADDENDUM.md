# Stage 5 addendum — непрерывность контекста между Agent-фазами

**Рабочая ветка:** `feature/tool-call-deduplicator`  
**Проверенный HEAD:** `d1c7bb15a86dbec4ea3dd7a743947ba7fdfa2648`  
**Статус:** IMPLEMENTED; MAVEN PASSED; MANUAL PARTIAL  
**Подтверждённый suite:** 407 tests, 0 failures, 0 errors, 1 skipped, `BUILD SUCCESS`.

## 1. Причина изменения

Исходная дедупликация работала в рамках одного Agent history. Но Research и Execution запускались в разных Agent instances. Повторное чтение одного файла в двух фазах не могло сослаться на первый результат, а task-wide repeated-call guard при этом мог блокировать повторный вызов.

Дополнительно информационные задачи, полностью выполненные на Research, ошибочно проходили Planner approval и запускали Execution.

## 2. Общий контекст задачи

Реализация добавляет `AgentConversationContext`:

- Research Agent и Execution Agent используют общий task-scoped transcript;
- общий context содержит assistant/tool сообщения и общий `ToolResultDeduplicator`;
- Execution может ссылаться на полный tool result Research, если повторный физический вызов возвращает абсолютно тот же результат;
- инструмент повторно выполняется: механизм дедупликации не является filesystem cache;
- изменившееся содержимое возвращается полностью;
- перед Execution Research prompt помечается как исторический, чтобы старые read-only ограничения не конфликтовали с утверждённым планом;
- Research summary не должен копироваться вторично в execution prompt, если он уже доступен в transcript.

Контекст является task-scoped и не переживает рестарт приложения. Если source result больше недоступен после compaction, pointer должен быть раскрыт в полный исходный результат либо чтение должно быть выполнено заново.

## 3. Согласование TaskBudget и loop protection

`TaskBudget` остаётся общим для всей задачи:

- deadline не сбрасывается между Research и Execution;
- суммарный лимит tool calls остаётся общим;
- identical-call loop guard является phase-local и сбрасывается при начале новой Agent-фазы.

Это разделяет защиту от повторного цикла модели и общий бюджет задачи. Повторные вызовы в новой фазе не должны блокироваться только потому, что такая же операция была выполнена в предыдущей фазе; общий лимит операций при этом сохраняется.

## 4. Завершение задач, не требующих исполнения

`TaskPlanner` может вернуть `AgentPlan` с пустыми `steps` и пустым `files_to_change`, если Research уже выполнил всё, что требовалось для ответа.

В этом случае:

- пустой план не содержит file scope;
- `TaskManager` завершает задачу без draft `SessionPlanState`, `WAITING_APPROVAL` и Execution;
- `ApplicationMessageService` возвращает прямой ответ Research без фиктивного approved plan;
- если остаётся диагностика или исправление кода, нужен обычный непустой план и стандартное approval flow.

## 5. Автоматические и пользовательские проверки

Пользователь подтвердил полный Maven suite на Java 25:

```text
Tests run: 407, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Ручной сценарий A подтверждён:

1. Agent дважды физически вызвал `read_file` для одного и того же файла в Research.
2. Первый результат был полным, второй — `HARNESS_TOOL_RESULT_REFERENCE` на первый.
3. Research корректно сообщил, что содержимое совпало.
4. Задача завершилась без plan approval и без Execution.
5. Файлы не изменились.

Сценарий подтвердил same-history deduplication и research-only completion.

## 6. Оставшиеся ручные сценарии

### Сценарий B — повторное чтение между Research и Execution

Попросить изменить файл и утвердить план. Research читает файл; после approval Execution повторно читает тот же путь.

Ожидается:

- обе фазы используют общий `AgentConversationContext`;
- повторный tool call физически выполняется;
- если содержимое совпало, Execution result становится pointer на полный результат Research;
- общий task call budget не сбрасывается;
- phase-local loop guard начинает новый отсчёт для Execution.

### Сценарий C — изменившееся содержимое

Попросить Research прочитать файл, изменить его вручную до Execution, затем вызвать чтение в Execution.

Ожидается полный новый результат, не pointer.

### Сценарий D — защита и compaction

Проверить, что `write_file`, `apply_patch`, `delete_file`, `maven` не дедуплицируются; пустой research-only plan не может содержать file scope; pointer восстанавливается после compaction; approval и scope guards работают как раньше.

## 7. Ограничения и следующие зависимости

- Общий transcript живёт только в пределах одной активной задачи.
- Ручной сценарий A не доказывает дедупликацию между Research и Execution; для этого нужен отдельный сценарий B.
- Research-only completion зависит от корректной классификации Planner. Автоматические тесты проверяют контракт, но ручная проверка модели остаётся обязательной.
- Полный suite 407 green не закрывает Gate 6: отдельно остаются TaskExecutionReport aggregation, историческая актуальность summaries и Gate checklist.
- Данные прошлых задач должны быть доступны как история, но не должны выдаваться за факты текущего workspace без проверки актуальности.

`pom.xml`, зависимости и версия приложения не являются частью функциональной спецификации этого этапа. Фактическая версия ветки определяется `pom.xml` (на проверенном HEAD — `1.8.8`).
