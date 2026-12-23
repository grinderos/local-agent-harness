package harness.application.task;

import harness.application.session.ChatSession;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.persistence.session.InMemorySessionRepository;
import harness.persistence.task.InMemoryTaskRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static harness.application.task.TaskExecutionReport.CompletionReason.INTERRUPTED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskRecoveryServiceTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void shouldMarkEveryNonTerminalTaskInterruptedWithRestartReasonAndPersistIt() {
        InMemorySessionRepository sessions = new InMemorySessionRepository();
        ChatSession session = ChatSession.create(
                RunMode.AGENT, temporaryDirectory, ModelSettings.defaultsFor(ModelProvider.OLLAMA));
        sessions.save(session);

        InMemoryTaskRepository tasks = new InMemoryTaskRepository();
        TaskSnapshot newTask = TaskSnapshot.create(session.id(), RunMode.PLAN, "New task");
        TaskSnapshot runningTask = TaskSnapshot.create(session.id(), RunMode.AGENT, "Running task")
                .withState(TaskState.RUNNING);
        tasks.save(newTask);
        tasks.save(runningTask);

        TaskRecoveryService.RecoveryResult result = new TaskRecoveryService(tasks, sessions).recover();

        assertEquals(2, result.interruptedTaskCount());
        assertEquals(0, result.orphanedTaskCount());
        for (TaskSnapshot original : List.of(newTask, runningTask)) {
            TaskSnapshot recovered = tasks.findById(original.id()).orElseThrow();
            assertEquals(TaskState.INTERRUPTED, recovered.state());
            assertEquals(INTERRUPTED, recovered.executionReport().completionReason());
            assertTrue(recovered.failure().contains("Interrupted"));
            assertTrue(recovered.failure().contains("not resumed automatically"));
            assertTrue(recovered.executionReport().completedAt() != null);
        }
    }

    @Test
    void shouldBeIdempotentAndReportOrphanedTaskWithoutDeletingIt() {
        InMemorySessionRepository sessions = new InMemorySessionRepository();
        InMemoryTaskRepository tasks = new InMemoryTaskRepository();
        UUID missingSessionId = UUID.randomUUID();
        TaskSnapshot orphan = TaskSnapshot.create(missingSessionId, RunMode.PLAN, "Orphaned task");
        tasks.save(orphan);
        TaskRecoveryService recovery = new TaskRecoveryService(tasks, sessions);

        TaskRecoveryService.RecoveryResult first = recovery.recover();
        TaskSnapshot interrupted = tasks.findById(orphan.id()).orElseThrow();
        TaskRecoveryService.RecoveryResult second = recovery.recover();

        assertEquals(List.of(orphan.id()), first.orphanedTaskIds());
        assertEquals(1, first.interruptedTaskCount());
        assertEquals(0, second.interruptedTaskCount(), "A recovered terminal task must not be changed again");
        assertEquals(TaskState.INTERRUPTED, tasks.findById(orphan.id()).orElseThrow().state());
        assertEquals(interrupted, tasks.findById(orphan.id()).orElseThrow());
        assertFalse(tasks.findById(orphan.id()).isEmpty(), "Orphaned task history must be retained for diagnosis");
    }
}
