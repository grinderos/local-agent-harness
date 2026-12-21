package harness.application.session;

import java.util.UUID;

/** Raised when an application use case refers to a session that does not exist. */
public class SessionNotFoundException extends RuntimeException {

    public SessionNotFoundException(UUID sessionId) {
        super("Session not found: " + sessionId);
    }
}
