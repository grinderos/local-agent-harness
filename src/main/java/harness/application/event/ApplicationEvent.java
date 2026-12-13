package harness.application.event;

import java.time.Instant;
import java.util.UUID;

/** Marker contract for events emitted by application use cases. */
public interface ApplicationEvent {

    UUID sessionId();

    Instant occurredAt();
}
