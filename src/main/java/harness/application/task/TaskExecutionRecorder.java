package harness.application.task;

import harness.agent.event.AgentExecutionEvent;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static harness.application.task.TaskExecutionReport.ChangeType;
import static harness.application.task.TaskExecutionReport.CompletionReason;
import static harness.application.task.TaskExecutionReport.FileChange;
import static harness.application.task.TaskExecutionReport.Phase;
import static harness.application.task.TaskExecutionReport.ToolExecution;
import static harness.application.task.TaskExecutionReport.ToolOutcome;
import static harness.application.task.TaskExecutionReport.ValidationResult;
import static harness.application.task.TaskExecutionReport.ValidationStatus;

/** Collects execution events for exactly one TaskManager-managed task. */
final class TaskExecutionRecorder {

    private static final int MAX_DIAGNOSTIC_LENGTH = 240;
    private static final Pattern EXIT_CODE_PATTERN = Pattern.compile("Exit code:\\s*(-?\\d+)");
    private static final Pattern ASSIGNMENT_SECRET_PATTERN = Pattern.compile(
            "(?i)(\\b(?:api[_-]?key|token|password|secret|authorization)\\b\\s*[\\\"]?\\s*[:=]\\s*[\\\"]?)([^\\s,;\\\"}]+)");
    private static final Pattern BEARER_PATTERN = Pattern.compile("(?i)Bearer\\s+[^\\s,;]+");

    private final Instant startedAt;
    private final List<PendingTool> pendingTools = new ArrayList<>();
    private final List<ToolExecution> toolExecutions = new ArrayList<>();
    private final List<FileChange> fileChanges = new ArrayList<>();
    private final List<ValidationResult> validations = new ArrayList<>();

    private boolean iterationLimitReached;
    private TaskExecutionReport completedReport;

    TaskExecutionRecorder(Instant startedAt) {
        this.startedAt = Objects.requireNonNull(startedAt, "Task start time must not be null");
    }

    synchronized void accept(Phase phase, AgentExecutionEvent event) {
        Objects.requireNonNull(phase, "Execution phase must not be null");
        Objects.requireNonNull(event, "Agent execution event must not be null");
        if (completedReport != null) {
            return;
        }

        switch (event.type()) {
            case TOOL_STARTED -> pendingTools.add(new PendingTool(
                    phase, event, safeInvocationSummary(event.toolName(), event.summary())));
            case TOOL_COMPLETED -> completeTool(phase, event);
            case ITERATION_LIMIT_REACHED -> iterationLimitReached = true;
        }
    }

    synchronized TaskExecutionReport finish(TaskState terminalState, String taskFailure) {
        Objects.requireNonNull(terminalState, "Terminal task state must not be null");
        if (!terminalState.isTerminal()) {
            throw new IllegalArgumentException("Execution report can only be finalized for a terminal task");
        }
        if (completedReport != null) {
            return completedReport;
        }

        Instant finishedAt = Instant.now();
        if (finishedAt.isBefore(startedAt)) {
            finishedAt = startedAt;
        }
        ToolOutcome pendingOutcome = terminalState == TaskState.CANCELLED
                ? ToolOutcome.CANCELLED : ToolOutcome.INTERRUPTED;
        for (PendingTool pending : pendingTools) {
            toolExecutions.add(new ToolExecution(
                    pending.phase,
                    safeToolCallId(pending.toolCallId),
                    safeToolName(pending.toolName),
                    pending.summary,
                    pendingOutcome,
                    pendingOutcome == ToolOutcome.CANCELLED
                            ? "Task was cancelled before the tool call completed."
                            : "Task ended before the tool call produced a completion event.",
                    pending.startedAt,
                    null
            ));
            if ("maven".equals(pending.toolName)) {
                validations.add(new ValidationResult(
                        pending.phase, "maven", pending.summary,
                        terminalState == TaskState.CANCELLED
                                ? ValidationStatus.UNKNOWN : ValidationStatus.ERROR,
                        null, false,
                        pendingOutcome == ToolOutcome.CANCELLED ? "Task cancelled during Maven execution."
                                : "Maven execution did not produce a completion result.",
                        pending.startedAt, finishedAt
                ));
            }
        }
        pendingTools.clear();

        CompletionReason completionReason = completionReason(terminalState);
        List<String> attentionItems = buildAttentionItems(taskFailure, completionReason);
        completedReport = new TaskExecutionReport(
                completionReason,
                toolExecutions,
                fileChanges,
                validations,
                attentionItems,
                startedAt,
                finishedAt
        );
        return completedReport;
    }

    private void completeTool(Phase phase, AgentExecutionEvent event) {
        PendingTool pending = removePendingTool(phase, event);
        Instant started = pending == null ? event.occurredAt() : pending.startedAt;
        String summary = safeInvocationSummary(event.toolName(), event.summary());
        String result = event.result() == null ? "" : event.result().trim();
        ToolOutcome outcome = classifyOutcome(event.toolName(), event.successful(), result);
        String outcomeSummary = summarizeOutcome(event.toolName(), result, outcome);

        toolExecutions.add(new ToolExecution(
                phase,
                safeToolCallId(event.toolCallId()),
                safeToolName(event.toolName()),
                summary,
                outcome,
                outcomeSummary,
                started,
                event.occurredAt()
        ));

        if (outcome == ToolOutcome.SUCCEEDED) {
            extractFileChange(phase, event.toolName(), result, event.occurredAt());
        }
        // A declined RUN/approval is not an executed validation attempt. Keep the tool outcome
        // for the audit/attention trail, but do not let it supersede a previous real validation.
        if ("maven".equals(event.toolName()) && outcome != ToolOutcome.APPROVAL_REJECTED) {
            validations.add(toValidationResult(phase, summary, result, outcome, started, event.occurredAt()));
        }
    }

    private PendingTool removePendingTool(Phase phase, AgentExecutionEvent completed) {
        for (int index = pendingTools.size() - 1; index >= 0; index--) {
            PendingTool candidate = pendingTools.get(index);
            if (candidate.phase == phase
                    && Objects.equals(candidate.toolCallId, completed.toolCallId())
                    && candidate.toolName.equals(completed.toolName())) {
                pendingTools.remove(index);
                return candidate;
            }
        }
        return null;
    }

    private ToolOutcome classifyOutcome(String toolName, boolean successful, String result) {
        if (!successful) {
            return ToolOutcome.FAILED;
        }
        String normalized = result.toLowerCase(Locale.ROOT);
        if ("delete_file".equals(toolName) && normalized.startsWith("deletion cancelled by user:")) {
            return ToolOutcome.APPROVAL_REJECTED;
        }
        if ("maven".equals(toolName) && normalized.startsWith("maven execution cancelled by user.")) {
            return ToolOutcome.APPROVAL_REJECTED;
        }
        if ("request_scope_extension".equals(toolName)
                && normalized.startsWith("scope extension rejected by user.")) {
            return ToolOutcome.APPROVAL_REJECTED;
        }
        if (hasFailedProcessStatus(toolName, result)) {
            return ToolOutcome.FAILED;
        }
        return ToolOutcome.SUCCEEDED;
    }

    private boolean hasFailedProcessStatus(String toolName, String result) {
        return !failedProcessStatus(toolName, result).isBlank();
    }

    private String failedProcessStatus(String toolName, String result) {
        if ("maven".equals(toolName)) {
            String status = statusLine(result);
            String normalized = status.toUpperCase(Locale.ROOT);
            return normalized.contains("BUILD FAILED") || normalized.contains("TIMEOUT") ? status : "";
        }
        if ("git_status".equals(toolName) || "git_diff".equals(toolName)) {
            return result.lines().map(String::trim)
                    .filter(line -> line.equalsIgnoreCase("Status: FAILED.")
                            || line.toUpperCase(Locale.ROOT).startsWith("STATUS: TIMEOUT"))
                    .findFirst().orElse("");
        }
        return "";
    }

    /** Keeps only useful, low-risk invocation context; query text and raw arguments are omitted. */
    private String safeInvocationSummary(String toolName, String summary) {
        if ("search_files".equals(toolName)) {
            return "Search file names in workspace";
        }
        if ("search_in_files".equals(toolName)) {
            return "Search file contents in workspace";
        }
        if ("git_status".equals(toolName)) {
            return "Read Git status";
        }
        if ("git_diff".equals(toolName)) {
            return "Read Git diff";
        }
        if ("request_scope_extension".equals(toolName)) {
            return "Request additional approved file scope";
        }
        if (summary == null || summary.isBlank()) {
            return "Tool execution";
        }
        return sanitize(summary);
    }

    private String summarizeOutcome(String toolName, String result, ToolOutcome outcome) {
        if (outcome == ToolOutcome.APPROVAL_REJECTED) {
            return "User declined the operation's approval request; it was not executed.";
        }
        if (outcome == ToolOutcome.CANCELLED) {
            return "Operation reported that it was cancelled.";
        }
        if (outcome == ToolOutcome.FAILED) {
            String processStatus = failedProcessStatus(toolName, result);
            if (!processStatus.isBlank()) {
                String exitCode = exitCode(result);
                return limit(processStatus + (exitCode.isBlank() ? "" : " " + exitCode));
            }
            String firstLine = result.lines().findFirst().orElse("Tool execution failed");
            String message = firstLine.replaceFirst("(?i)^Tool execution failed:\\s*", "");
            return limit(sanitize(message));
        }
        if ("maven".equals(toolName)) {
            String status = statusLine(result);
            String exitCode = exitCode(result);
            return status.isBlank() ? "Maven process completed; no build status was reported."
                    : status + (exitCode.isBlank() ? "" : " " + exitCode);
        }
        String fileChange = fileChangeDescription(toolName, result);
        return fileChange.isBlank() ? "Tool completed successfully." : fileChange;
    }

    private void extractFileChange(Phase phase, String toolName, String result, Instant occurredAt) {
        FileChange change = switch (toolName) {
            case "create_file" -> fileChangeFromPrefix(phase, ChangeType.CREATED, toolName,
                    result, "File created successfully: ", occurredAt);
            case "write_file" -> fileChangeFromPrefix(phase, ChangeType.UPDATED, toolName,
                    result, "File overwritten successfully: ", occurredAt);
            case "apply_patch" -> fileChangeFromPrefix(phase, ChangeType.UPDATED, toolName,
                    result, "Patch applied successfully: ", occurredAt);
            case "delete_file" -> fileChangeFromPrefix(phase, ChangeType.DELETED, toolName,
                    result, "File deleted successfully: ", occurredAt);
            default -> null;
        };
        if (change != null) {
            fileChanges.add(change);
        }
    }

    private FileChange fileChangeFromPrefix(
            Phase phase, ChangeType type, String toolName, String result, String prefix, Instant occurredAt) {
        String path = pathFromPrefix(toolName, result, prefix);
        return path == null ? null : new FileChange(phase, type, path, occurredAt);
    }

    private String fileChangeDescription(String toolName, String result) {
        return switch (toolName) {
            case "create_file" -> prefixValue(toolName, result, "File created successfully: ", "Created file: ");
            case "write_file" -> prefixValue(toolName, result, "File overwritten successfully: ", "Updated file: ");
            case "apply_patch" -> prefixValue(toolName, result, "Patch applied successfully: ", "Patched file: ");
            case "delete_file" -> prefixValue(toolName, result, "File deleted successfully: ", "Deleted file: ");
            default -> "";
        };
    }

    private String prefixValue(String toolName, String value, String prefix, String label) {
        String path = pathFromPrefix(toolName, value, prefix);
        return path == null ? "" : label + path;
    }

    private String pathFromPrefix(String toolName, String value, String prefix) {
        if (!value.startsWith(prefix)) {
            return null;
        }
        String path = value.substring(prefix.length()).trim();
        String patchMetadata = " (1 replacement).";
        if ("apply_patch".equals(toolName) && path.endsWith(patchMetadata)) {
            path = path.substring(0, path.length() - patchMetadata.length()).trim();
        }
        path = sanitize(path);
        return path.isBlank() ? null : path;
    }

    private String safeToolName(String toolName) {
        String safeName = sanitize(toolName);
        return safeName.isBlank() ? "unknown_tool" : safeName;
    }

    private String safeToolCallId(String toolCallId) {
        return toolCallId == null ? null : sanitize(toolCallId);
    }

    private ValidationResult toValidationResult(
            Phase phase,
            String invocationSummary,
            String result,
            ToolOutcome outcome,
            Instant startedAt,
            Instant completedAt
    ) {
        ValidationStatus status;
        if (outcome == ToolOutcome.APPROVAL_REJECTED) {
            status = ValidationStatus.APPROVAL_REJECTED;
        } else if (outcome == ToolOutcome.CANCELLED) {
            status = ValidationStatus.UNKNOWN;
        } else {
            String statusLine = statusLine(result).toUpperCase(Locale.ROOT);
            if (statusLine.contains("BUILD SUCCESS")) {
                status = ValidationStatus.PASSED;
            } else if (statusLine.contains("BUILD FAILED")) {
                status = ValidationStatus.FAILED;
            } else if (statusLine.contains("TIMEOUT")) {
                status = ValidationStatus.TIMED_OUT;
            } else if (outcome == ToolOutcome.FAILED) {
                status = ValidationStatus.ERROR;
            } else {
                status = ValidationStatus.UNKNOWN;
            }
        }

        Integer exitCode = null;
        Matcher matcher = EXIT_CODE_PATTERN.matcher(result);
        if (matcher.find()) {
            try {
                exitCode = Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException ignored) {
                // A malformed diagnostic must not make task completion fail.
            }
        }
        String diagnostic = statusLine(result);
        if (exitCode != null) {
            diagnostic = diagnostic.isBlank() ? "Exit code: " + exitCode
                    : diagnostic + " Exit code: " + exitCode + ".";
        }
        if (diagnostic.isBlank()) {
            diagnostic = outcomeSummaryForValidation(outcome);
        }
        boolean outputTruncated = result.contains("[Output truncated:")
                || result.contains("[Output was truncated]")
                || result.contains("[Tool result truncated by Harness]");
        return new ValidationResult(
                phase, "maven", invocationSummary, status, exitCode, outputTruncated,
                sanitize(diagnostic), startedAt, completedAt
        );
    }

    private String outcomeSummaryForValidation(ToolOutcome outcome) {
        return switch (outcome) {
            case FAILED -> "Maven invocation failed before a build status was available.";
            case APPROVAL_REJECTED -> "Maven execution was rejected by user approval.";
            case CANCELLED -> "Maven execution was cancelled.";
            case INTERRUPTED -> "Maven execution was interrupted.";
            case SUCCEEDED -> "Maven process completed without a recognized build status.";
        };
    }

    private String statusLine(String result) {
        return result.lines()
                .map(String::trim)
                .filter(line -> line.startsWith("Status:"))
                .findFirst()
                .map(this::limit)
                .orElse("");
    }

    private String exitCode(String result) {
        Matcher matcher = EXIT_CODE_PATTERN.matcher(result);
        return matcher.find() ? "Exit code: " + matcher.group(1) + "." : "";
    }

    private CompletionReason completionReason(TaskState terminalState) {
        return switch (terminalState) {
            case COMPLETED -> hasUnresolvedIssues()
                    ? CompletionReason.PARTIAL_SUCCESS : CompletionReason.SUCCESS;
            case PLAN_REJECTED -> CompletionReason.PLAN_REJECTED;
            case CANCELLED -> CompletionReason.CANCELLED;
            case FAILED -> iterationLimitReached ? CompletionReason.ITERATION_LIMIT : CompletionReason.FAILED;
            case INTERRUPTED -> CompletionReason.INTERRUPTED;
            case NEW, RESEARCHING, PLANNING, WAITING_APPROVAL, RUNNING ->
                    throw new IllegalArgumentException("Task is not in a terminal state: " + terminalState);
        };
    }

    private boolean hasUnresolvedIssues() {
        boolean unresolvedToolOutcome = toolExecutions.stream().anyMatch(execution -> {
            if ("maven".equals(execution.toolName())) {
                // Maven failures are represented by validation attempts and evaluated after
                // superseding retries. A rejected approval has no validation attempt to inspect.
                return execution.outcome() == ToolOutcome.APPROVAL_REJECTED;
            }
            return execution.outcome() != ToolOutcome.SUCCEEDED;
        });
        boolean unresolvedValidation = TaskExecutionReport.latestValidationAttempts(validations).stream()
                .anyMatch(validation -> validation.status() != ValidationStatus.PASSED);
        return unresolvedToolOutcome || unresolvedValidation;
    }

    private List<String> buildAttentionItems(String taskFailure, CompletionReason completionReason) {
        List<String> items = new ArrayList<>();
        for (ToolExecution execution : toolExecutions) {
            if ("maven".equals(execution.toolName())) {
                if (execution.outcome() == ToolOutcome.APPROVAL_REJECTED) {
                    items.add("maven — operation was not executed because approval was declined or timed out.");
                }
                // Failed/successful/canceled Maven attempts are represented below by the latest
                // validation state for each target, avoiding duplicate and superseded warnings.
                continue;
            }
            switch (execution.outcome()) {
                case FAILED -> items.add(execution.toolName() + " — " + execution.outcomeSummary());
                case APPROVAL_REJECTED -> items.add(execution.toolName()
                        + " — operation was not executed because approval was declined.");
                case CANCELLED -> items.add(execution.toolName() + " — operation was cancelled before completion.");
                case INTERRUPTED -> items.add(execution.toolName() + " — operation did not complete.");
                case SUCCEEDED -> { }
            }
        }
        for (ValidationResult validation : TaskExecutionReport.latestValidationAttempts(validations)) {
            if (validation.status() == ValidationStatus.PASSED) {
                continue;
            }
            String diagnostic = validation.diagnostic().isBlank()
                    ? validation.status().name() : validation.diagnostic();
            items.add(validation.name() + " (" + validation.invocationSummary() + ") — "
                    + validation.status() + ": " + diagnostic);
        }
        if (completionReason == CompletionReason.ITERATION_LIMIT) {
            items.add("Agent reached the maximum iteration limit before returning a final response.");
        }
        if (taskFailure != null && !taskFailure.isBlank()
                && completionReason != CompletionReason.CANCELLED) {
            items.add("Task failure: " + limit(sanitize(taskFailure)));
        }
        return List.copyOf(items);
    }

    private String sanitize(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String sanitized = BEARER_PATTERN.matcher(value).replaceAll("Bearer <redacted>");
        sanitized = ASSIGNMENT_SECRET_PATTERN.matcher(sanitized).replaceAll("$1<redacted>");
        return limit(sanitized.replace('\r', ' ').replace('\n', ' ').trim());
    }

    private String limit(String value) {
        if (value.length() <= MAX_DIAGNOSTIC_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_DIAGNOSTIC_LENGTH - 1) + "…";
    }

    private static final class PendingTool {
        private final Phase phase;
        private final String toolCallId;
        private final String toolName;
        private final String summary;
        private final Instant startedAt;

        private PendingTool(Phase phase, AgentExecutionEvent event, String safeSummary) {
            this.phase = phase;
            this.toolCallId = event.toolCallId();
            this.toolName = event.toolName();
            this.summary = safeSummary;
            this.startedAt = event.occurredAt();
        }
    }
}
