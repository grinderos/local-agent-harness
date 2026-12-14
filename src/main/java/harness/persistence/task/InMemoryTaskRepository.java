package harness.persistence.task;

import harness.application.task.TaskRepository;
import harness.application.task.TaskSnapshot;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** In-memory task storage used until task persistence is introduced. */
public final class InMemoryTaskRepository implements TaskRepository {

    private final Map<UUID, TaskSnapshot> tasks = new LinkedHashMap<>();
    private final Map<UUID, Long> saveOrder = new HashMap<>();
    private long nextSaveOrder;

    @Override
    public synchronized TaskSnapshot save(TaskSnapshot task) {
        Objects.requireNonNull(task, "Task must not be null");
        tasks.put(task.id(), task);
        saveOrder.put(task.id(), ++nextSaveOrder);
        return task;
    }

    @Override
    public synchronized Optional<TaskSnapshot> findById(UUID taskId) {
        Objects.requireNonNull(taskId, "Task id must not be null");
        return Optional.ofNullable(tasks.get(taskId));
    }

    @Override
    public synchronized List<TaskSnapshot> findBySessionId(UUID sessionId) {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        List<TaskSnapshot> result = new ArrayList<>();
        for (TaskSnapshot task : tasks.values()) {
            if (task.sessionId().equals(sessionId)) {
                result.add(task);
            }
        }
        result.sort(Comparator.comparing(TaskSnapshot::updatedAt).reversed()
                .thenComparing(Comparator.comparingLong(
                        (TaskSnapshot task) -> saveOrder.get(task.id())
                ).reversed()));
        return List.copyOf(result);
    }
}
