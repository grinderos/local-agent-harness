package harness.persistence.session;

/** Raised when persisted session data cannot be read or safely updated. */
public final class SessionPersistenceException extends RuntimeException {

    public SessionPersistenceException(String message) {
        super(message);
    }

    public SessionPersistenceException(String message, Throwable cause) {
        super(message, cause);
    }
}
