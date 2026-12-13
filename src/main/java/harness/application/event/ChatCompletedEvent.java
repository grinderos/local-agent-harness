package harness.application.event;

import harness.model.ChatMessage;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record ChatCompletedEvent(
        UUID sessionId,
        ChatMessage assistantMessage,
        Instant occurredAt
) implements ApplicationEvent {

    public ChatCompletedEvent {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        Objects.requireNonNull(assistantMessage, "Assistant message must not be null");
        Objects.requireNonNull(occurredAt, "Event time must not be null");
    }

    public static ChatCompletedEvent now(UUID sessionId, ChatMessage assistantMessage) {
        return new ChatCompletedEvent(sessionId, assistantMessage, Instant.now());
    }
}
