package harness.persistence.task;

import harness.application.task.TaskSnapshot;
import harness.config.RunMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonTaskRepositorySessionDeletionTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void shouldPersistSessionTaskDeletionAndExposeAllTasksForRecovery() {
        Path storage = temporaryDirectory.resolve("tasks.json");
        UUID deletedSessionId = UUID.randomUUID();
        UUID retainedSessionId = UUID.randomUUID();
        TaskSnapshot deletedTask = TaskSnapshot.create(deletedSessionId, RunMode.PLAN, "Delete with session");
        TaskSnapshot retainedTask = TaskSnapshot.create(retainedSessionId, RunMode.AGENT, "Keep this task");

        JsonTaskRepository repository = new JsonTaskRepository(storage);
        repository.save(deletedTask);
        repository.save(retainedTask);

        assertEquals(2, repository.findAll().size());
        assertEquals(1, repository.deleteBySessionId(deletedSessionId).size());

        JsonTaskRepository restarted = new JsonTaskRepository(storage);
        assertTrue(restarted.findById(deletedTask.id()).isEmpty());
        assertEquals(retainedTask, restarted.findById(retainedTask.id()).orElseThrow());
        assertEquals(1, restarted.findAll().size());
        assertTrue(restarted.findBySessionId(deletedSessionId).isEmpty());
    }
}
