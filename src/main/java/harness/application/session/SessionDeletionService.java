package harness.application.session;

import harness.application.task.TaskRepository;
import harness.application.task.TaskSnapshot;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Coordinates deletion of a session and its task history across the two persistence stores.
 *
 * <p>The session is removed first. If task-history deletion then fails, the original session
 * snapshot is restored. A process crash between the two store operations can leave orphaned task
 * records; startup recovery reports those records and never silently discards them. An explicit
 * bulk cleanup may remove such orphaned records.</p>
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
            restoreSessions(List.of(existing), deletionFailure);
            throw new SessionDeletionException(
                    "Failed to delete task history for session " + sessionId
                            + "; the session restore was attempted.", deletionFailure);
        }
    }

    /** Returns deletion counts without changing persistent state. */
    public BulkDeletionPreview previewDeleteAllExcept(UUID retainedSessionId) {
        Objects.requireNonNull(retainedSessionId, "Retained session id must not be null");
        List<ChatSession> sessions = sessionRepository.findAll();
        if (sessions.stream().noneMatch(session -> session.id().equals(retainedSessionId))) {
            throw new SessionNotFoundException(retainedSessionId);
        }

        Set<UUID> knownSessionIds = new HashSet<>();
        sessions.forEach(session -> knownSessionIds.add(session.id()));

        int sessionsToDelete = (int) sessions.stream()
                .filter(session -> !session.id().equals(retainedSessionId))
                .count();
        List<TaskSnapshot> tasksToDelete = taskRepository.findAll().stream()
                .filter(task -> !task.sessionId().equals(retainedSessionId))
                .toList();
        int orphanedTasks = (int) tasksToDelete.stream()
                .filter(task -> !knownSessionIds.contains(task.sessionId()))
                .count();

        return new BulkDeletionPreview(retainedSessionId, sessionsToDelete, tasksToDelete.size(), orphanedTasks);
    }

    /**
     * Deletes all sessions and task records except those belonging to the active session.
     * The whole operation is rejected before mutation when any deleted session has a running task.
     */
    public BulkDeletionResult deleteAllExcept(UUID retainedSessionId) {
        BulkDeletionPreview preview = previewDeleteAllExcept(retainedSessionId);
        List<ChatSession> sessionsToDelete = sessionRepository.findAll().stream()
                .filter(session -> !session.id().equals(retainedSessionId))
                .toList();

        for (ChatSession session : sessionsToDelete) {
            if (taskRunning.test(session.id())) {
                throw new IllegalStateException(
                        "Cannot clear session history while a task is running in session " + session.id());
            }
        }

        List<ChatSession> deletedSessions = sessionRepository.deleteAllExcept(retainedSessionId);
        try {
            List<TaskSnapshot> deletedTasks = taskRepository.deleteAllExceptSession(retainedSessionId);
            return new BulkDeletionResult(
                    retainedSessionId,
                    deletedSessions.size(),
                    deletedTasks.size(),
                    preview.orphanedTaskCount());
        } catch (RuntimeException deletionFailure) {
            restoreSessions(deletedSessions, deletionFailure);
            throw new SessionDeletionException(
                    "Failed to delete task history during bulk session cleanup; session restore was attempted.",
                    deletionFailure);
        }
    }

    private void restoreSessions(List<ChatSession> sessions, RuntimeException originalFailure) {
        for (ChatSession session : sessions) {
            try {
                sessionRepository.save(session);
            } catch (RuntimeException rollbackFailure) {
                originalFailure.addSuppressed(rollbackFailure);
            }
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

    public record BulkDeletionPreview(
            UUID retainedSessionId,
            int sessionCount,
            int taskCount,
            int orphanedTaskCount
    ) {
        public BulkDeletionPreview {
            Objects.requireNonNull(retainedSessionId, "Retained session id must not be null");
            if (sessionCount < 0 || taskCount < 0 || orphanedTaskCount < 0
                    || orphanedTaskCount > taskCount) {
                throw new IllegalArgumentException("Bulk deletion counts are invalid");
            }
        }
    }

    public record BulkDeletionResult(
            UUID retainedSessionId,
            int deletedSessionCount,
            int deletedTaskCount,
            int deletedOrphanedTaskCount
    ) {
        public BulkDeletionResult {
            Objects.requireNonNull(retainedSessionId, "Retained session id must not be null");
            if (deletedSessionCount < 0 || deletedTaskCount < 0 || deletedOrphanedTaskCount < 0
                    || deletedOrphanedTaskCount > deletedTaskCount) {
                throw new IllegalArgumentException("Bulk deletion counts are invalid");
            }
        }
    }

    public static final class SessionDeletionException extends RuntimeException {
        public SessionDeletionException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
