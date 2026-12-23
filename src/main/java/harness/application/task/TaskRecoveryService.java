package harness.application.task;

import harness.application.session.SessionRepository;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Performs safe startup recovery for task snapshots left by a previous application process.
 * Non-terminal tasks are marked INTERRUPTED with an explicit restart-interruption reason. No task is
 * automatically resumed. Orphaned task records are retained and reported for diagnosis.
 */
public final class TaskRecoveryService {

    public static final String PROCESS_INTERRUPTION_REASON =
            "Interrupted because the application stopped before the task completed. "
                    + "The task was not resumed automatically.";

    private final TaskRepository taskRepository;
    private final SessionRepository sessionRepository;

    public TaskRecoveryService(TaskRepository taskRepository, SessionRepository sessionRepository) {
        this.taskRepository = Objects.requireNonNull(taskRepository, "Task repository must not be null");
        this.sessionRepository = Objects.requireNonNull(sessionRepository, "Session repository must not be null");
    }

    /** Marks every non-terminal task as interrupted and reports tasks whose owning session is missing. */
    public RecoveryResult recover() {
        Set<UUID> sessionIds = new HashSet<>();
        sessionRepository.findAll().forEach(session -> sessionIds.add(session.id()));

        List<UUID> interruptedTaskIds = new ArrayList<>();
        List<UUID> orphanedTaskIds = new ArrayList<>();
        for (TaskSnapshot task : taskRepository.findAll()) {
            if (!sessionIds.contains(task.sessionId())) {
                orphanedTaskIds.add(task.id());
            }
            if (!task.state().isTerminal()) {
                TaskSnapshot interrupted = task.markInterrupted(PROCESS_INTERRUPTION_REASON);
                taskRepository.save(interrupted);
                interruptedTaskIds.add(task.id());
            }
        }
        return new RecoveryResult(interruptedTaskIds, orphanedTaskIds);
    }

    public record RecoveryResult(List<UUID> interruptedTaskIds, List<UUID> orphanedTaskIds) {

        public RecoveryResult {
            Objects.requireNonNull(interruptedTaskIds, "Interrupted task ids must not be null");
            Objects.requireNonNull(orphanedTaskIds, "Orphaned task ids must not be null");
            interruptedTaskIds = List.copyOf(interruptedTaskIds);
            orphanedTaskIds = List.copyOf(orphanedTaskIds);
        }

        public int interruptedTaskCount() {
            return interruptedTaskIds.size();
        }

        public int orphanedTaskCount() {
            return orphanedTaskIds.size();
        }
    }
}
