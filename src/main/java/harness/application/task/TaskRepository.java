package harness.application.task;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage port for task snapshots. */
public interface TaskRepository {

    TaskSnapshot save(TaskSnapshot task);

    Optional<TaskSnapshot> findById(UUID taskId);

    List<TaskSnapshot> findBySessionId(UUID sessionId);
}
