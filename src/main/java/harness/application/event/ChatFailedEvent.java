package harness.application.event;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record ChatFailedEvent(
        UUID sessionId,
        String reason,
        Instant occurredAt
) implements ApplicationEvent {

    public ChatFailedEvent {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Failure reason must not be empty");
        }
        Objects.requireNonNull(occurredAt, "Event time must not be null");
    }

    public static ChatFailedEvent now(UUID sessionId, String reason) {
        return new ChatFailedEvent(sessionId, reason, Instant.now());
    }
}
