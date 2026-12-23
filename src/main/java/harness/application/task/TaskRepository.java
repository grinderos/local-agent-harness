package harness.application.task;

import java.util.List;
import java.util.Optional;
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
}
