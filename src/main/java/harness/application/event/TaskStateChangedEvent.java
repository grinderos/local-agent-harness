package harness.application.event;

import harness.application.task.TaskState;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Published whenever an application-managed task changes lifecycle state. */
public record TaskStateChangedEvent(
        UUID sessionId,
        UUID taskId,
        TaskState previousState,
        TaskState newState,
        String message,
        Instant occurredAt
) implements ApplicationEvent {

    public TaskStateChangedEvent {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        Objects.requireNonNull(taskId, "Task id must not be null");
        Objects.requireNonNull(newState, "New task state must not be null");
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("Task state event message must not be empty");
        }
        Objects.requireNonNull(occurredAt, "Event time must not be null");
    }

    public static TaskStateChangedEvent now(
            UUID sessionId,
            UUID taskId,
            TaskState previousState,
            TaskState newState,
            String message
    ) {
        return new TaskStateChangedEvent(sessionId, taskId, previousState, newState, message, Instant.now());
    }
}
