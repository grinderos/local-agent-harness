# Дополнение к DEVELOPMENT_PLAN.md — Maven во время PLAN research

**Применяется к:** `feature/session-plan` и последующим веткам, содержащим Session Plan lifecycle  
**Базовый HEAD исходной реализации:** `facc2003ae132634234d0b222814f2040525f3b6`  
**Уточнение:** research efficiency refinement на `feature/console-upgrade`

Это дополнение является нормативным уточнением к разделу **4. PLAN — исследование и планирование без изменений** и чек-листу **Этапа 6 — Gate** в `DEVELOPMENT_PLAN.md`.

## Уточнённая семантика PLAN

PLAN остаётся режимом исследования и планирования без файловых изменений, выполняемых инструментами записи/удаления Harness:

- Workspace read/search и Git read tools разрешены.
- `WRITE_WORKSPACE` и `DELETE_WORKSPACE` запрещены на уровне tool dispatch, даже если модель напрямую запросит соответствующий tool.
- `RUN_BUILD` разрешён только для зарегистрированного инструмента `maven` с его ограниченной схемой целей (`compile`, `test`, `package`; опциональные `clean` и `test_class` в рамках схемы).
- Каждый вызов Maven требует отдельного пользовательского подтверждения с точным токеном `RUN`. Без подтверждения процесс не запускается.
- Произвольные shell-команды и произвольные Maven goals не разрешаются.

## Побочные эффекты Maven

Подтверждение `RUN` — осознанное разрешение пользователем на потенциально side-effecting build process. Maven plugins и project build code могут выполнять произвольный код, обращаться к внешним ресурсам и создавать/изменять файлы workspace (типичный пример — `target/`). Это справедливо и для режима PLAN.

Следовательно, корректная гарантия PLAN формулируется так: **Harness не допускает файловые изменения через свои write/delete tools; Maven запускается только после явного `RUN` и не является гарантированно read-only процессом.** Предупреждение о побочных эффектах должно показываться до подтверждения.

## Отчётность и критерии проверки

Каждый вызов Maven во время Research фиксируется в `TaskExecutionReport` с фазой `WORKSPACE_RESEARCH`. Учитываются одобрение/отказ, результат процесса, exit code, timeout и validation status.

Research обязан использовать релевантные workspace evidence tools. Evidence может быть получено чтением/поиском файлов, Git status/diff либо Maven. Для задачи, где пользователь просит только выполнить build/test и сообщить результат, Maven result сам по себе является достаточным evidence — дополнительные чтения не требуются. Если пользователь просит диагностировать или исправить проблему в исходном коде, Research Agent после Maven output должен прочитать только failing test и непосредственно связанный production file; дополнительные файлы — при конкретной необходимости. Если пользователь явно просит полный scan/audit/inventory, допускается широкий обзор проекта.

## Критерии проверки

1. `ToolPolicy` разрешает `RUN_BUILD` в PLAN, но запрещает workspace write/delete; CHAT не получает инструменты.
2. Tool definitions включают `maven` в Research, а write/delete tools отсутствуют и блокируются при прямом dispatch.
3. Отказ от `RUN` не запускает Maven subprocess.
4. Одобренный Maven-вызов отражается в execution report с фазой `WORKSPACE_RESEARCH` и корректным validation status.
5. Явно запрошенный Maven/test выполняется первым tool call research-фазы, до directory listing/search/file reads.
6. Maven-only verification допускает итог без file reads; кодовая диагностика после Maven использует только файлы из ошибки/теста и прямые зависимости.
7. Явно запрошенный полный scan допускает repository-wide исследование; без такого запроса broad scan не выполняется.
8. Пользователь подтверждает полный Maven suite на Java 25 и ручной end-to-end прогон.

Сам Stage 3 и research-efficiency refinement не переводят Gate 6 в `PASSED`.
