package harness.agent.event;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Structured, transient trace event. Full arguments/results are retained for diagnostic UI,
 * while frontends choose how much detail to render by default. Session ID is null only
 * for Agents created through the legacy constructors without session context.
 */
public record AgentExecutionEvent(
        UUID sessionId,
        Type type,
        int iteration,
        int maxIterations,
        String toolCallId,
        String toolName,
        String summary,
        String arguments,
        String result,
        boolean successful,
        Instant occurredAt
) {

    public AgentExecutionEvent {
        Objects.requireNonNull(type, "Event type must not be null");
        if (iteration <= 0 || maxIterations <= 0 || iteration > maxIterations) {
            throw new IllegalArgumentException("Invalid Agent iteration values");
        }
        Objects.requireNonNull(occurredAt, "Event time must not be null");
        if (type != Type.ITERATION_LIMIT_REACHED) {
            if (toolName == null || toolName.isBlank()) {
                throw new IllegalArgumentException("Tool name must not be empty");
            }
            if (summary == null || summary.isBlank()) {
                throw new IllegalArgumentException("Tool summary must not be empty");
            }
        }
    }

    public enum Type {
        TOOL_STARTED,
        TOOL_COMPLETED,
        ITERATION_LIMIT_REACHED
    }
}
