package harness.persistence.task;

/** Raised when persisted task data cannot be read or safely updated. */
public final class TaskPersistenceException extends RuntimeException {

    public TaskPersistenceException(String message) {
        super(message);
    }

    public TaskPersistenceException(String message, Throwable cause) {
        super(message, cause);
    }
}
