package harness.application.message;

import harness.config.RunMode;

import java.util.Objects;

/** User-facing result produced by the mode-aware application message workflow. */
public record SessionMessageResult(
        RunMode mode,
        Status status,
        String content
) {

    public SessionMessageResult {
        Objects.requireNonNull(mode, "Run mode must not be null");
        Objects.requireNonNull(status, "Message result status must not be null");
        if (content == null) {
            throw new IllegalArgumentException("Message result content must not be null");
        }
    }

    public enum Status {
        COMPLETED,
        PLAN_REJECTED
    }
}
