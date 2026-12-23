package harness.application.task;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Storage port for task snapshots. */
public interface TaskRepository {

    TaskSnapshot save(TaskSnapshot task);

    Optional<TaskSnapshot> findById(UUID taskId);

    /** Returns all task snapshots ordered by most recently updated first. */
    List<TaskSnapshot> findAll();

    List<TaskSnapshot> findBySessionId(UUID sessionId);

    /** Deletes and returns every task belonging to the supplied session. */
    List<TaskSnapshot> deleteBySessionId(UUID sessionId);

    /**
     * Deletes all task records except those owned by the retained session. Records whose session
     * no longer exists are also deleted; this is an explicit user-requested cleanup operation.
     *
     * <p>The default implementation processes one owning session at a time and restores already
     * deleted snapshots if a later deletion fails. Persistent repositories may override this with
     * a single-snapshot implementation.</p>
     */
    default List<TaskSnapshot> deleteAllExceptSession(UUID retainedSessionId) {
        Objects.requireNonNull(retainedSessionId, "Retained session id must not be null");
        Set<UUID> sessionIds = new LinkedHashSet<>();
        for (TaskSnapshot task : findAll()) {
            if (!task.sessionId().equals(retainedSessionId)) {
                sessionIds.add(task.sessionId());
            }
        }

        List<TaskSnapshot> deleted = new ArrayList<>();
        try {
            for (UUID sessionId : sessionIds) {
                deleted.addAll(deleteBySessionId(sessionId));
            }
            return List.copyOf(deleted);
        } catch (RuntimeException deletionFailure) {
            for (TaskSnapshot task : deleted) {
                try {
                    save(task);
                } catch (RuntimeException restoreFailure) {
                    deletionFailure.addSuppressed(restoreFailure);
                }
            }
            throw deletionFailure;
        }
    }
}
