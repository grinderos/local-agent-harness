package harness.application.session;

import harness.application.task.TaskRepository;
import harness.application.task.TaskSnapshot;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Coordinates deletion of a session and its task history across the two persistence stores.
 *
 * <p>The session is removed first. If task-history deletion then fails, the original session
 * snapshot is restored. A process crash between the two store operations can leave orphaned task
 * records; startup recovery reports those records and never silently discards them.</p>
 */
public final class SessionDeletionService {

    private final SessionRepository sessionRepository;
    private final TaskRepository taskRepository;
    private final Predicate<UUID> taskRunning;

    public SessionDeletionService(
            SessionRepository sessionRepository,
            TaskRepository taskRepository,
            Predicate<UUID> taskRunning
    ) {
        this.sessionRepository = Objects.requireNonNull(sessionRepository, "Session repository must not be null");
        this.taskRepository = Objects.requireNonNull(taskRepository, "Task repository must not be null");
        this.taskRunning = Objects.requireNonNull(taskRunning, "Task-running predicate must not be null");
    }

    /** Deletes the session and every associated task/report. A session with a running task cannot be deleted. */
    public DeletionResult deleteSession(UUID sessionId) {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        if (taskRunning.test(sessionId)) {
            throw new IllegalStateException("Cannot delete a session while one of its tasks is running");
        }

        ChatSession existing = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new SessionNotFoundException(sessionId));
        if (!sessionRepository.deleteById(sessionId)) {
            throw new IllegalStateException("Session disappeared while it was being deleted: " + sessionId);
        }

        try {
            List<TaskSnapshot> deletedTasks = taskRepository.deleteBySessionId(sessionId);
            return new DeletionResult(sessionId, deletedTasks.size());
        } catch (RuntimeException deletionFailure) {
            try {
                sessionRepository.save(existing);
            } catch (RuntimeException rollbackFailure) {
                deletionFailure.addSuppressed(rollbackFailure);
            }
            throw new SessionDeletionException(
                    "Failed to delete task history for session " + sessionId
                            + "; the session restore was attempted.", deletionFailure);
        }
    }

    public record DeletionResult(UUID sessionId, int deletedTaskCount) {
        public DeletionResult {
            Objects.requireNonNull(sessionId, "Deleted session id must not be null");
            if (deletedTaskCount < 0) {
                throw new IllegalArgumentException("Deleted task count must not be negative");
            }
        }
    }

    public static final class SessionDeletionException extends RuntimeException {
        public SessionDeletionException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
