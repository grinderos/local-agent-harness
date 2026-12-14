package harness.persistence.task;

import harness.application.task.TaskSnapshot;
import harness.config.RunMode;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InMemoryTaskRepositoryTest {

    @Test
    void shouldSaveFindAndListTasksBySession() {
        InMemoryTaskRepository repository = new InMemoryTaskRepository();
        UUID sessionId = UUID.randomUUID();
        TaskSnapshot first = TaskSnapshot.create(sessionId, RunMode.PLAN, "Inspect the project");
        TaskSnapshot second = TaskSnapshot.create(sessionId, RunMode.AGENT, "Implement a feature");
        TaskSnapshot unrelated = TaskSnapshot.create(UUID.randomUUID(), RunMode.PLAN, "Other session task");

        repository.save(first);
        repository.save(second);
        repository.save(unrelated);

        assertTrue(repository.findById(first.id()).isPresent());
        assertEquals(2, repository.findBySessionId(sessionId).size());
        assertEquals(second.id(), repository.findBySessionId(sessionId).getFirst().id());
    }

    @Test
    void shouldReplaceTaskSnapshotWhenStateChanges() {
        InMemoryTaskRepository repository = new InMemoryTaskRepository();
        TaskSnapshot created = TaskSnapshot.create(UUID.randomUUID(), RunMode.PLAN, "Create a plan");
        TaskSnapshot researching = created.withState(harness.application.task.TaskState.RESEARCHING);

        repository.save(created);
        repository.save(researching);

        assertEquals(1, repository.findBySessionId(created.sessionId()).size());
        assertEquals(harness.application.task.TaskState.RESEARCHING,
                repository.findById(created.id()).orElseThrow().state());
    }
}
