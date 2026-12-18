# Local Agent Harness — журнал реализации

**Последнее обновление:** 2026-12-18  
**Рабочая ветка:** `feature/session-plan`  
**Базовый HEAD перед текущим пакетом:** `8e8e777225f00cfccf7e38745913e841d54fb92d`  
**Версия проекта:** `1.8.2`  
**Java release:** `25`  
**Build tool:** Maven 3.9.6  
**JSON:** Jackson `2.18.12`  
**Tests:** JUnit Jupiter `5.10.2`

## 1. Подтверждённая база

Последний полный Maven suite, выполненный пользователем до текущих изменений:

```text
Tests run: 331, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

Stage 5.1–5.6 и интеграционные исправления Gate 6 имеют зелёный baseline на 331 тесте. Gate 6 в целом остаётся `NOT PASSED`: для завершения требуется ручной AGENT end-to-end прогон с реальным Maven subprocess под JDK 25 и повторное прохождение проверок файлового scope.

| Область | Статус | Комментарий |
|---|---|---|
| Stage 4 — базовый workspace/Agent workflow | DONE | 245 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.1 — context budgets | DONE | 257 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.2 — safe history compaction | DONE | 270 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.3 — task budgets / loop protection | DONE | 286 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.4 — cancellation | DONE | 300 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.5 — structured task results | DONE | 313 tests, 0 failures, 0 errors, 1 skipped |
| Stage 5.6 — workflow integration tests | DONE | 320 tests, 0 failures, 0 errors, 1 skipped |
| Gate 6 — readiness | NOT PASSED | 331-test suite green; требуется ручная проверка с JDK 25 |

## 2. Согласованный scope ветки `feature/session-plan`

Пользователь утвердил следующие доработки:

1. Сессия владеет активным планом; PLAN создаёт черновик, AGENT утверждает его при первом выполнении и переиспользует дальше.
2. `/plan new` и `/plan update` управляют созданием новой редакции или обновлением плана на основании истории.
3. Agent получает историю сессии, исходную задачу, актуальный план и результаты предыдущих задач; ContextManager/ConversationCompactor сохраняют важные сведения при сжатии контекста.
4. Maven разрешается в PLAN/AGENT во время исследования, но каждый запуск требует `RUN`.
5. Дополнительные файлы разрешаются только отдельным запросом Agent и подтверждением `ALLOW`; общий лимит scope — 32 файла.
6. Approval timeout — 10 минут; ввод должен читаться через единый ConsoleInput без потери строк после timeout.

Полная спецификация: `SESSION_PLAN_FEATURE_PLAN.md`.

## 3. Текущий пакет — этап 1: SessionPlanState

**Статус: подготовлено; ожидает полного Maven suite на Java 25. Не считать DONE до результата пользователя.**

Добавлено:

- `SessionPlanState` — неизменяемое состояние плана сессии: исходный запрос, план, статус `DRAFT`/`APPROVED`, номер редакции, результаты исследования, названия использованных read tools и история scope extensions.
- `approve()` — перевод текущей редакции в APPROVED без изменения её номера и файлового scope.
- `reviseDraft(...)` — создание следующей черновой редакции с сохранением исходной задачи и сбросом старых scope extensions.
- `withApprovedScopeExtension(...)` — модель данных для добавления только уже одобренного расширения; проверяет статус, дубликаты и лимит `AgentPlan.MAX_ALLOWED_FILES`. Workspace path validation и пользовательский approval будут подключены на этапе 4.
- `ChatSession.planState` — план теперь часть immutable session snapshot; сохранена source-compatible восьмиаргументная перегрузка конструктора.
- `ChatSession.withMode`, `withModelSettings`, append message сохраняют план; смена workspace сбрасывает план и связанные права.
- `SessionService.savePlanState`, `approveCurrentPlan`, `clearPlanState` — прикладные операции для управления планом.
- Добавлено 10 unit tests для модели состояния, сохранения в repository, сохранения плана при смене режима и инвалидации при смене workspace.

Локальная ограниченная проверка исходников выполнена компилятором JDK 21 с временными test doubles для недостающих внешних типов; она подтвердила синтаксис изменённых классов и тестов. Это **не** заменяет проектную сборку и не подтверждает совместимость с Maven/Java 25.

Ожидаемое число тестов после текущего пакета: 341 (331 подтверждённый baseline + 10 новых тестов). Это расчёт, не результат фактического запуска.

## 4. Следующие этапы

| Этап | Содержание | Статус |
|---|---|---|
| 1 | SessionPlanState и хранение плана в ChatSession | PREPARED — ожидает Maven |
| 2 | Переиспользование утверждённого плана, история Agent, `/plan new`, `/plan update` | NOT STARTED |
| 3 | Maven в PLAN/AGENT research | NOT STARTED |
| 4 | Динамическое расширение файлового scope с `ALLOW` | NOT STARTED |
| 5 | ConsoleInput и timeout approval 10 минут | NOT STARTED |
| 6 | Общая документация, интеграционные и ручные проверки | NOT STARTED |

`pom.xml`, версия приложения и зависимости не изменялись.
