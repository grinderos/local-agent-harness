package harness.application.event;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record ChatStartedEvent(UUID sessionId, Instant occurredAt) implements ApplicationEvent {

    public ChatStartedEvent {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        Objects.requireNonNull(occurredAt, "Event time must not be null");
    }

    public static ChatStartedEvent now(UUID sessionId) {
        return new ChatStartedEvent(sessionId, Instant.now());
    }
}
