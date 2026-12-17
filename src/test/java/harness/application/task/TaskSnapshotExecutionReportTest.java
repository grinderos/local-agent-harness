package harness.application.task;

import harness.config.RunMode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static harness.application.task.TaskExecutionReport.CompletionReason;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskSnapshotExecutionReportTest {

    @Test
    void shouldCreateTerminalReportForLegacyTaskSnapshotConstructor() {
        Instant createdAt = Instant.now();
        Instant updatedAt = createdAt.plusSeconds(1);
        TaskSnapshot snapshot = new TaskSnapshot(
                UUID.randomUUID(), UUID.randomUUID(), RunMode.AGENT, "Implement a change",
                TaskState.FAILED, null, List.of(), null, Boolean.TRUE, null,
                "Workspace research failed", createdAt, updatedAt);

        assertEquals(CompletionReason.FAILED, snapshot.executionReport().completionReason());
        assertEquals(createdAt, snapshot.executionReport().startedAt());
        assertEquals(updatedAt, snapshot.executionReport().completedAt());
        assertTrue(snapshot.executionReport().attentionItems().getFirst().contains("Task failed"));
    }
    @Test
    void shouldFinalizeInProgressReportWhenSnapshotMovesDirectlyToTerminalState() {
        Instant createdAt = Instant.now();
        TaskSnapshot snapshot = TaskSnapshot.create(
                UUID.randomUUID(), RunMode.PLAN, "Inspect workspace");

        TaskSnapshot failed = snapshot.withFailure("Research failed").withState(TaskState.FAILED);

        assertEquals(CompletionReason.FAILED, failed.executionReport().completionReason());
        assertTrue(failed.executionReport().completedAt() != null);
    }

}
