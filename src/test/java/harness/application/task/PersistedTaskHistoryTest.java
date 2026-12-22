package harness.application.task;

import harness.application.task.TaskExecutionReport.CompletionReason;
import harness.application.task.TaskExecutionReport.Phase;
import harness.application.task.TaskExecutionReport.ValidationStatus;
import harness.config.RunMode;
import harness.persistence.task.JsonTaskRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

class PersistedTaskHistoryTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void shouldRenderPersistedTaskAndMavenOutcomeAsHistoricalContextAfterRestart() {
        Path storageFile = temporaryDirectory.resolve("tasks.json");
        UUID sessionId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-22T10:00:00Z");
        Instant validationStartedAt = createdAt.plusSeconds(1);
        Instant validationCompletedAt = createdAt.plusSeconds(2);
        TaskExecutionReport report = new TaskExecutionReport(
                CompletionReason.SUCCESS,
                List.of(),
                List.of(),
                List.of(new TaskExecutionReport.ValidationResult(
                        Phase.WORKSPACE_RESEARCH,
                        "maven",
                        "goal=test",
                        ValidationStatus.PASSED,
                        0,
                        false,
                        "BUILD SUCCESS",
                        validationStartedAt,
                        validationCompletedAt
                )),
                List.of(),
                validationStartedAt,
                validationCompletedAt
        );
        TaskSnapshot previousTask = new TaskSnapshot(
                UUID.randomUUID(), sessionId, RunMode.PLAN,
                "TASK-PERSISTENCE-MARKER-20261222: inspect the service",
                TaskState.COMPLETED,
                "The service was inspected before application restart.",
                List.of("read_file"), null, null, "Inspection completed.", null,
                report, createdAt, validationCompletedAt.plusSeconds(1)
        );

        new JsonTaskRepository(storageFile).save(previousTask);
        JsonTaskRepository restartedRepository = new JsonTaskRepository(storageFile);
        String history = TaskHistoryContextRenderer.render(
                restartedRepository.findBySessionId(sessionId)).content();

        assertTrue(history.contains("TASK-PERSISTENCE-MARKER-20261222"));
        assertTrue(history.contains("The service was inspected before application restart."));
        assertTrue(history.contains("BUILD SUCCESS"));
        assertTrue(history.contains("PASSED"));
    }
}
