package harness.application.task;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Immutable, frontend-independent facts observed while a PLAN or AGENT task runs.
 * Model-authored narrative remains in {@link TaskSnapshot#response()} and is not
 * treated as verified execution data.
 */
public record TaskExecutionReport(
        CompletionReason completionReason,
        List<ToolExecution> toolExecutions,
        List<FileChange> fileChanges,
        List<ValidationResult> validations,
        List<String> attentionItems,
        Instant startedAt,
        Instant completedAt
) {

    public TaskExecutionReport {
        Objects.requireNonNull(completionReason, "Completion reason must not be null");
        Objects.requireNonNull(toolExecutions, "Tool executions must not be null");
        Objects.requireNonNull(fileChanges, "File changes must not be null");
        Objects.requireNonNull(validations, "Validation results must not be null");
        Objects.requireNonNull(attentionItems, "Attention items must not be null");
        Objects.requireNonNull(startedAt, "Report start time must not be null");

        toolExecutions = List.copyOf(toolExecutions);
        fileChanges = List.copyOf(fileChanges);
        validations = List.copyOf(validations);
        attentionItems = List.copyOf(attentionItems);

        if (toolExecutions.stream().anyMatch(Objects::isNull)
                || fileChanges.stream().anyMatch(Objects::isNull)
                || validations.stream().anyMatch(Objects::isNull)
                || attentionItems.stream().anyMatch(item -> item == null || item.isBlank())) {
            throw new IllegalArgumentException("Execution report must not contain null or blank items");
        }
        if (completionReason == CompletionReason.IN_PROGRESS && completedAt != null) {
            throw new IllegalArgumentException("An in-progress report cannot have a completion time");
        }
        if (completionReason != CompletionReason.IN_PROGRESS && completedAt == null) {
            throw new IllegalArgumentException("A completed report must have a completion time");
        }
        if (completedAt != null && completedAt.isBefore(startedAt)) {
            throw new IllegalArgumentException("Report completion time must not be before its start time");
        }
    }

    public static TaskExecutionReport inProgress(Instant startedAt) {
        return new TaskExecutionReport(
                CompletionReason.IN_PROGRESS, List.of(), List.of(), List.of(), List.of(), startedAt, null);
    }

    public enum CompletionReason {
        IN_PROGRESS,
        SUCCESS,
        PARTIAL_SUCCESS,
        PLAN_REJECTED,
        FAILED,
        ITERATION_LIMIT,
        CANCELLED
    }

    public enum Phase {
        WORKSPACE_RESEARCH,
        AGENT_EXECUTION
    }

    public enum ToolOutcome {
        SUCCEEDED,
        FAILED,
        APPROVAL_REJECTED,
        CANCELLED,
        INTERRUPTED
    }

    public enum ChangeType {
        CREATED,
        UPDATED,
        DELETED
    }

    public enum ValidationStatus {
        PASSED,
        FAILED,
        TIMED_OUT,
        APPROVAL_REJECTED,
        ERROR,
        UNKNOWN
    }

    /**
     * One observed tool attempt. Arguments and raw tool output are deliberately omitted:
     * they can contain source code, credentials or other sensitive workspace data.
     */
    public record ToolExecution(
            Phase phase,
            String toolCallId,
            String toolName,
            String summary,
            ToolOutcome outcome,
            String outcomeSummary,
            Instant startedAt,
            Instant completedAt
    ) {
        public ToolExecution {
            Objects.requireNonNull(phase, "Tool execution phase must not be null");
            if (toolName == null || toolName.isBlank()) {
                throw new IllegalArgumentException("Tool name must not be empty");
            }
            if (summary == null || summary.isBlank()) {
                throw new IllegalArgumentException("Tool summary must not be empty");
            }
            Objects.requireNonNull(outcome, "Tool outcome must not be null");
            if (outcomeSummary == null || outcomeSummary.isBlank()) {
                throw new IllegalArgumentException("Tool outcome summary must not be empty");
            }
            Objects.requireNonNull(startedAt, "Tool start time must not be null");
            if (completedAt != null && completedAt.isBefore(startedAt)) {
                throw new IllegalArgumentException("Tool completion time must not be before its start time");
            }
            if (outcome == ToolOutcome.INTERRUPTED && completedAt != null) {
                throw new IllegalArgumentException("An interrupted tool execution cannot have a completion time");
            }
            if (outcome != ToolOutcome.INTERRUPTED && outcome != ToolOutcome.CANCELLED && completedAt == null) {
                throw new IllegalArgumentException("A finished tool execution must have a completion time");
            }
        }
    }

    /** A successful file-system operation observed from a tool's success result. */
    public record FileChange(Phase phase, ChangeType type, String path, Instant occurredAt) {
        public FileChange {
            Objects.requireNonNull(phase, "File change phase must not be null");
            Objects.requireNonNull(type, "File change type must not be null");
            if (path == null || path.isBlank()) {
                throw new IllegalArgumentException("Changed file path must not be empty");
            }
            Objects.requireNonNull(occurredAt, "File change time must not be null");
        }
    }

    /** A concise result parsed from the Maven tool's process status, not from model narration. */
    public record ValidationResult(
            Phase phase,
            String name,
            String invocationSummary,
            ValidationStatus status,
            Integer exitCode,
            boolean outputTruncated,
            String diagnostic,
            Instant startedAt,
            Instant completedAt
    ) {
        public ValidationResult {
            Objects.requireNonNull(phase, "Validation phase must not be null");
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("Validation name must not be empty");
            }
            if (invocationSummary == null || invocationSummary.isBlank()) {
                throw new IllegalArgumentException("Validation invocation summary must not be empty");
            }
            Objects.requireNonNull(status, "Validation status must not be null");
            if (diagnostic == null) {
                throw new IllegalArgumentException("Validation diagnostic must not be null");
            }
            Objects.requireNonNull(startedAt, "Validation start time must not be null");
            Objects.requireNonNull(completedAt, "Validation completion time must not be null");
            if (completedAt.isBefore(startedAt)) {
                throw new IllegalArgumentException("Validation completion time must not be before its start time");
            }
        }
    }
}
