package harness.application.message;

import harness.application.task.TaskExecutionReport;
import harness.config.RunMode;

import java.util.Objects;
import java.util.Optional;

/** User-facing result produced by the mode-aware application message workflow. */
public record SessionMessageResult(
        RunMode mode,
        Status status,
        String content,
        Optional<TaskExecutionReport> executionReport
) {

    /** Source-compatible constructor for CHAT and existing frontend adapters. */
    public SessionMessageResult(RunMode mode, Status status, String content) {
        this(mode, status, content, Optional.empty());
    }

    public SessionMessageResult {
        Objects.requireNonNull(mode, "Run mode must not be null");
        Objects.requireNonNull(status, "Message result status must not be null");
        if (content == null) {
            throw new IllegalArgumentException("Message result content must not be null");
        }
        Objects.requireNonNull(executionReport, "Execution report optional must not be null");
        if (executionReport.isPresent() && mode == RunMode.CHAT) {
            throw new IllegalArgumentException("CHAT results must not contain a task execution report");
        }
    }

    public enum Status {
        COMPLETED,
        PLAN_REJECTED,
        CANCELLED
    }
}
