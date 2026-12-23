package harness.persistence.task;

import harness.application.task.TaskSnapshot;
import harness.config.RunMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonTaskRepositoryBulkDeletionTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void shouldPersistDeletionOfAllNonRetainedAndOrphanTaskRecords() {
        Path storage = temporaryDirectory.resolve("tasks.json");
        JsonTaskRepository repository = new JsonTaskRepository(storage);
        UUID retainedSessionId = UUID.randomUUID();
        UUID deletedSessionId = UUID.randomUUID();
        UUID missingSessionId = UUID.randomUUID();

        TaskSnapshot retainedTask = TaskSnapshot.create(retainedSessionId, RunMode.PLAN, "Retained task");
        TaskSnapshot deletedTask = TaskSnapshot.create(deletedSessionId, RunMode.AGENT, "Deleted task");
        TaskSnapshot orphanTask = TaskSnapshot.create(missingSessionId, RunMode.PLAN, "Orphan task");
        repository.save(retainedTask);
        repository.save(deletedTask);
        repository.save(orphanTask);

        assertEquals(2, repository.deleteAllExceptSession(retainedSessionId).size());

        JsonTaskRepository restartedRepository = new JsonTaskRepository(storage);
        assertEquals(1, restartedRepository.findAll().size());
        assertEquals(retainedTask, restartedRepository.findById(retainedTask.id()).orElseThrow());
        assertTrue(restartedRepository.findById(deletedTask.id()).isEmpty());
        assertTrue(restartedRepository.findById(orphanTask.id()).isEmpty());
    }
}
