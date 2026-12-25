package harness.persistence.task;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import harness.agent.planning.AgentPlan;
import harness.application.task.TaskExecutionReport;
import harness.application.task.TaskSnapshot;
import harness.application.task.TaskState;
import harness.config.RunMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static harness.application.task.TaskExecutionReport.CompletionReason;
import static harness.application.task.TaskExecutionReport.Phase;
import static harness.application.task.TaskExecutionReport.ValidationStatus;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonTaskRepositoryTest {

    private static final Instant CREATED_AT = Instant.parse("2026-12-22T10:00:00Z");

    @TempDir
    Path temporaryDirectory;

    @Test
    void shouldPersistAndRestoreCompleteTaskSnapshotAndExecutionReport() throws Exception {
        Path storageFile = temporaryDirectory.resolve("tasks.json");
        UUID sessionId = UUID.randomUUID();
        TaskSnapshot original = completedTask(sessionId, "Inspect the service and verify its tests");

        JsonTaskRepository firstProcess = new JsonTaskRepository(storageFile);
        firstProcess.save(original);

        JsonTaskRepository restartedProcess = new JsonTaskRepository(storageFile);
        TaskSnapshot restored = restartedProcess.findById(original.id()).orElseThrow();

        assertEquals(original, restored);
        assertEquals(original.plan(), restored.plan());
        assertEquals(original.executionReport(), restored.executionReport());
        assertEquals(JsonTaskRepository.CURRENT_SCHEMA_VERSION,
                new ObjectMapper().readTree(read(storageFile)).path("schemaVersion").intValue());
    }

    @Test
    void shouldPreserveEveryMavenAttemptAndLatestVersusSupersededResultsAfterRestart() {
        Path storageFile = temporaryDirectory.resolve("tasks.json");
        TaskSnapshot original = completedTask(UUID.randomUUID(), "Check validation history");
        JsonTaskRepository firstProcess = new JsonTaskRepository(storageFile);
        firstProcess.save(original);

        TaskSnapshot restored = new JsonTaskRepository(storageFile)
                .findById(original.id()).orElseThrow();
        TaskExecutionReport report = restored.executionReport();

        assertEquals(3, report.validations().size(), "All executed Maven attempts must remain in the audit trail");
        assertEquals(2, report.latestValidations().size());
        assertEquals(1, report.supersededValidations().size());
        assertEquals(ValidationStatus.FAILED, report.supersededValidations().getFirst().status());
        assertEquals(ValidationStatus.PASSED, report.latestValidations().getFirst().status());
        assertEquals("BUILD FAILED", report.supersededValidations().getFirst().diagnostic());
        assertEquals("BUILD SUCCESS", report.latestValidations().getFirst().diagnostic());
    }

    @Test
    void shouldKeepMostRecentlySavedTaskFirstAfterRestartWhenUpdatedAtIsEqual() {
        Path storageFile = temporaryDirectory.resolve("tasks.json");
        JsonTaskRepository repository = new JsonTaskRepository(storageFile);
        UUID sessionId = UUID.randomUUID();
        TaskSnapshot first = inProgressTask(UUID.randomUUID(), sessionId, "First task", CREATED_AT);
        TaskSnapshot second = inProgressTask(UUID.randomUUID(), sessionId, "Second task", CREATED_AT);

        repository.save(first);
        repository.save(second);
        assertEquals(second.id(), repository.findBySessionId(sessionId).getFirst().id());

        JsonTaskRepository restarted = new JsonTaskRepository(storageFile);
        assertEquals(second.id(), restarted.findBySessionId(sessionId).getFirst().id());
    }

    @Test
    void shouldReplaceExistingTaskSnapshotWithoutCreatingADuplicate() {
        Path storageFile = temporaryDirectory.resolve("tasks.json");
        JsonTaskRepository repository = new JsonTaskRepository(storageFile);
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        TaskSnapshot created = inProgressTask(taskId, sessionId, "Initial request", CREATED_AT);
        TaskSnapshot updated = inProgressTask(taskId, sessionId, "Initial request", CREATED_AT.plusSeconds(5));

        repository.save(created);
        repository.save(updated);

        assertEquals(1, repository.findBySessionId(sessionId).size());
        assertEquals(updated, new JsonTaskRepository(storageFile).findById(taskId).orElseThrow());
    }

    @Test
    void shouldStartWithNoTasksWhenStorageFileDoesNotExist() {
        JsonTaskRepository repository = new JsonTaskRepository(temporaryDirectory.resolve("missing.json"));

        assertTrue(repository.findBySessionId(UUID.randomUUID()).isEmpty());
    }

    @Test
    void shouldRejectUnsupportedSchemaVersionInsteadOfStartingWithEmptyTasks() throws Exception {
        Path storageFile = temporaryDirectory.resolve("tasks.json");
        Files.writeString(storageFile, "{\"schemaVersion\":999,\"tasks\":[]}");

        TaskPersistenceException exception = assertThrows(
                TaskPersistenceException.class,
                () -> new JsonTaskRepository(storageFile)
        );

        assertTrue(exception.getMessage().contains("Unsupported task storage schema version"));
    }

    @Test
    void shouldRejectMalformedJsonInsteadOfSilentlyDiscardingTaskHistory() throws Exception {
        Path storageFile = temporaryDirectory.resolve("tasks.json");
        Files.writeString(storageFile, "{not-json");

        assertThrows(TaskPersistenceException.class, () -> new JsonTaskRepository(storageFile));
    }

    @Test
    void shouldRejectDuplicateTaskIdsInStorage() throws Exception {
        Path storageFile = temporaryDirectory.resolve("tasks.json");
        JsonTaskRepository writer = new JsonTaskRepository(storageFile);
        writer.save(completedTask(UUID.randomUUID(), "A completed task"));

        ObjectMapper mapper = new ObjectMapper();
        JsonNode root = mapper.readTree(read(storageFile));
        ArrayNode storedTasks = (ArrayNode) root.get("tasks");
        storedTasks.add(storedTasks.get(0).deepCopy());
        Files.writeString(storageFile, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(root));

        assertThrows(TaskPersistenceException.class, () -> new JsonTaskRepository(storageFile));
    }

    @Test
    void shouldRestoreInMemoryStateWhenPersistenceFails() throws Exception {
        Path blockingFile = temporaryDirectory.resolve("not-a-directory");
        Files.writeString(blockingFile, "This file prevents creation of a child directory.");
        JsonTaskRepository repository = new JsonTaskRepository(blockingFile.resolve("tasks.json"));
        TaskSnapshot task = completedTask(UUID.randomUUID(), "This write must fail");

        assertThrows(TaskPersistenceException.class, () -> repository.save(task));

        assertTrue(repository.findById(task.id()).isEmpty(),
                "A failed disk write must not leave the repository's in-memory state ahead of disk");
        assertFalse(Files.exists(blockingFile.resolve("tasks.json")));
    }

    @Test
    void shouldRejectEmptyOrWhitespaceOnlyStorageFile() throws Exception {
        Path storageFile = temporaryDirectory.resolve("tasks.json");

        Files.writeString(storageFile, "");
        assertThrows(TaskPersistenceException.class, () -> new JsonTaskRepository(storageFile));

        Files.writeString(storageFile, "  \n ");
        assertThrows(TaskPersistenceException.class, () -> new JsonTaskRepository(storageFile));

        assertTrue(Files.exists(storageFile), "A rejected storage file must not be deleted");
    }

    @Test
    void shouldRejectNullRootAndWrongRootType() throws Exception {
        Path storageFile = temporaryDirectory.resolve("tasks.json");

        for (String content : List.of("null", "[1,2,3]", "42", "\"text\"")) {
            Files.writeString(storageFile, content);

            TaskPersistenceException exception = assertThrows(
                    TaskPersistenceException.class,
                    () -> new JsonTaskRepository(storageFile),
                    "Content must not load silently as an empty store: " + content);
            assertTrue(exception.getMessage().contains(storageFile.toString()),
                    "Diagnostic message must name the storage file: " + exception.getMessage());
        }
    }

    @Test
    void shouldRejectMissingOrNullTasksArray() throws Exception {
        Path storageFile = temporaryDirectory.resolve("tasks.json");

        Files.writeString(storageFile, "{\"schemaVersion\":2}");
        TaskPersistenceException exception = assertThrows(
                TaskPersistenceException.class,
                () -> new JsonTaskRepository(storageFile));
        assertTrue(exception.getMessage().contains("does not contain a tasks array"));

        Files.writeString(storageFile, "{\"schemaVersion\":2,\"tasks\":null}");
        assertThrows(TaskPersistenceException.class, () -> new JsonTaskRepository(storageFile));
    }

    @Test
    void shouldRejectNullTaskElement() throws Exception {
        Path storageFile = temporaryDirectory.resolve("tasks.json");
        Files.writeString(storageFile, "{\"schemaVersion\":2,\"tasks\":[null]}");

        TaskPersistenceException exception = assertThrows(
                TaskPersistenceException.class,
                () -> new JsonTaskRepository(storageFile));

        assertTrue(exception.getMessage().contains("contains a null task"));
    }

    @Test
    void shouldRejectMissingOrZeroSchemaVersion() throws Exception {
        Path storageFile = temporaryDirectory.resolve("tasks.json");

        Files.writeString(storageFile, "{\"tasks\":[]}");
        TaskPersistenceException exception = assertThrows(
                TaskPersistenceException.class,
                () -> new JsonTaskRepository(storageFile));
        assertTrue(exception.getMessage().contains("Unsupported task storage schema version"));

        Files.writeString(storageFile, "{\"schemaVersion\":0,\"tasks\":[]}");
        assertThrows(TaskPersistenceException.class, () -> new JsonTaskRepository(storageFile));
    }

    @Test
    void shouldRejectInvalidTaskFieldsWithOriginalCause() throws Exception {
        Path storageFile = temporaryDirectory.resolve("tasks.json");
        JsonTaskRepository writer = new JsonTaskRepository(storageFile);
        writer.save(completedTask(UUID.randomUUID(), "Audit task"));

        ObjectMapper mapper = new ObjectMapper();
        String original = Files.readString(storageFile);

        assertFieldRejected(mapper, storageFile, original, root -> firstTask(root).put("id", "not-a-uuid"));
        assertFieldRejected(mapper, storageFile, original, root -> firstTask(root).put("mode", "NOT_A_MODE"));
        assertFieldRejected(mapper, storageFile, original, root -> firstTask(root).put("state", "NOT_A_STATE"));
        assertFieldRejected(mapper, storageFile, original, root -> firstTask(root).put("createdAt", "yesterday"));
        assertFieldRejected(mapper, storageFile, original, root ->
                ((ObjectNode) firstTask(root).get("executionReport")).put("completionReason", "NOT_A_REASON"));
        assertFieldRejected(mapper, storageFile, original, root -> {
            ObjectNode report = (ObjectNode) firstTask(root).get("executionReport");
            ObjectNode execution = (ObjectNode) ((ArrayNode) report.get("toolExecutions")).get(0);
            execution.put("startedAt", "yesterday");
        });
    }

    @Test
    void shouldRejectDirectoryAsStorageFile() throws Exception {
        Path directory = Files.createDirectory(temporaryDirectory.resolve("tasks.json"));

        TaskPersistenceException exception = assertThrows(
                TaskPersistenceException.class,
                () -> new JsonTaskRepository(directory));

        assertTrue(exception.getMessage().contains("not a regular file"));
        assertTrue(exception.getMessage().contains(directory.toString()));
    }

    @Test
    void shouldPreserveStorageFileContentWhenLoadingFails() throws Exception {
        Path storageFile = temporaryDirectory.resolve("tasks.json");
        String unsupportedDocument = "{\"schemaVersion\":999,\"tasks\":[]}";
        Files.writeString(storageFile, unsupportedDocument);

        assertThrows(TaskPersistenceException.class, () -> new JsonTaskRepository(storageFile));

        assertEquals(unsupportedDocument, Files.readString(storageFile),
                "A rejected storage document must not be overwritten or deleted");
    }

    @Test
    void shouldRemoveTemporaryFileAfterSuccessfulSave() throws Exception {
        Path storageFile = temporaryDirectory.resolve("tasks.json");
        JsonTaskRepository repository = new JsonTaskRepository(storageFile);
        repository.save(inProgressTask(UUID.randomUUID(), UUID.randomUUID(), "Inspect the service", CREATED_AT));

        assertNoTemporaryFiles();
        assertEquals(JsonTaskRepository.CURRENT_SCHEMA_VERSION,
                new ObjectMapper().readTree(read(storageFile)).path("schemaVersion").intValue());
    }

    @Test
    void shouldRollBackSaveAndPreservePreviousSnapshotWhenAtomicReplaceFails() throws Exception {
        Path storageFile = temporaryDirectory.resolve("tasks.json");
        Path backupFile = temporaryDirectory.resolve("tasks.json.bak");
        JsonTaskRepository repository = new JsonTaskRepository(storageFile);
        UUID sessionId = UUID.randomUUID();
        TaskSnapshot saved = inProgressTask(UUID.randomUUID(), sessionId, "Inspect the service", CREATED_AT);
        repository.save(saved);
        String successfulSnapshot = read(storageFile);

        Files.move(storageFile, backupFile);
        Files.createDirectory(storageFile);
        TaskSnapshot updated = saved.withResponse("The service was updated.");

        TaskPersistenceException exception = assertThrows(
                TaskPersistenceException.class, () -> repository.save(updated));

        assertTrue(exception.getMessage().contains("Failed to save task storage"), exception.getMessage());
        assertTrue(exception.getMessage().contains(storageFile.toString()), exception.getMessage());
        assertNotNull(exception.getCause(), "File-system cause must be preserved");
        assertEquals(saved, repository.findById(saved.id()).orElseThrow(),
                "A failed save must restore the previous task snapshot");
        assertEquals(successfulSnapshot, Files.readString(backupFile),
                "The last successful snapshot must not be modified by a failed write");
        assertTrue(Files.isDirectory(storageFile),
                "The failed atomic replace must not destroy the target path");
        assertNoTemporaryFiles();

        Files.delete(storageFile);
        Files.move(backupFile, storageFile);
        repository.save(inProgressTask(UUID.randomUUID(), sessionId, "Add a task", CREATED_AT.plusSeconds(30)));

        JsonTaskRepository restarted = new JsonTaskRepository(storageFile);
        assertEquals(2, restarted.findAll().size(),
                "Subsequent saves must work after the storage path was repaired");
    }

    @Test
    void shouldRollBackSessionTaskDeletionAndKeepOrderingWhenAtomicReplaceFails() throws Exception {
        Path storageFile = temporaryDirectory.resolve("tasks.json");
        Path backupFile = temporaryDirectory.resolve("tasks.json.bak");
        JsonTaskRepository repository = new JsonTaskRepository(storageFile);
        UUID sessionId = UUID.randomUUID();
        TaskSnapshot first = inProgressTask(UUID.randomUUID(), sessionId, "First request", CREATED_AT);
        TaskSnapshot second = inProgressTask(UUID.randomUUID(), sessionId, "Second request", CREATED_AT.plusSeconds(1));
        repository.save(first);
        repository.save(second);
        assertEquals(List.of(second.id(), first.id()), ids(repository.findBySessionId(sessionId)));

        Files.move(storageFile, backupFile);
        Files.createDirectory(storageFile);

        TaskPersistenceException exception = assertThrows(
                TaskPersistenceException.class, () -> repository.deleteBySessionId(sessionId));

        assertTrue(exception.getMessage().contains("Failed to save task storage"), exception.getMessage());
        assertNotNull(exception.getCause(), "File-system cause must be preserved");
        assertEquals(List.of(second.id(), first.id()), ids(repository.findBySessionId(sessionId)),
                "A failed deletion must restore task records and their save order");
        assertNoTemporaryFiles();

        Files.delete(storageFile);
        Files.move(backupFile, storageFile);
        List<TaskSnapshot> removed = repository.deleteBySessionId(sessionId);
        assertEquals(2, removed.size());
        assertTrue(removed.stream().anyMatch(task -> task.id().equals(first.id())));
        assertTrue(removed.stream().anyMatch(task -> task.id().equals(second.id())));
        assertTrue(repository.findBySessionId(sessionId).isEmpty());

        JsonTaskRepository restarted = new JsonTaskRepository(storageFile);
        assertTrue(restarted.findBySessionId(sessionId).isEmpty());
    }

    private static List<UUID> ids(List<TaskSnapshot> tasks) {
        return tasks.stream().map(TaskSnapshot::id).toList();
    }

    @Test
    void shouldRollBackBulkDeletionAndKeepOrderingWhenAtomicReplaceFails() throws Exception {
        Path storageFile = temporaryDirectory.resolve("tasks.json");
        Path backupFile = temporaryDirectory.resolve("tasks.json.bak");
        JsonTaskRepository repository = new JsonTaskRepository(storageFile);
        UUID retainedSessionId = UUID.randomUUID();
        UUID otherSessionId = UUID.randomUUID();
        TaskSnapshot retained = inProgressTask(UUID.randomUUID(), retainedSessionId, "Retained task", CREATED_AT);
        TaskSnapshot removable = inProgressTask(UUID.randomUUID(), otherSessionId, "Removable task", CREATED_AT);
        repository.save(retained);
        repository.save(removable);

        Files.move(storageFile, backupFile);
        Files.createDirectory(storageFile);

        TaskPersistenceException exception = assertThrows(
                TaskPersistenceException.class, () -> repository.deleteAllExceptSession(retainedSessionId));

        assertTrue(exception.getMessage().contains("Failed to save task storage"), exception.getMessage());
        assertNotNull(exception.getCause(), "File-system cause must be preserved");
        assertEquals(List.of(removable.id(), retained.id()),
                repository.findAll().stream().map(TaskSnapshot::id).toList(),
                "A failed bulk deletion must restore every removed task with its save order");
        assertTrue(Files.isDirectory(storageFile), "The failed atomic replace must not destroy the target path");
        assertNoTemporaryFiles();

        Files.delete(storageFile);
        Files.move(backupFile, storageFile);
        List<TaskSnapshot> removed = repository.deleteAllExceptSession(retainedSessionId);
        assertEquals(List.of(removable.id()), removed.stream().map(TaskSnapshot::id).toList(),
                "Bulk deletion must work again after the storage path was repaired");

        JsonTaskRepository restarted = new JsonTaskRepository(storageFile);
        assertEquals(List.of(retained.id()),
                restarted.findAll().stream().map(TaskSnapshot::id).toList());
    }

    private void assertNoTemporaryFiles() throws Exception {
        try (var files = Files.list(temporaryDirectory)) {
            assertTrue(files.noneMatch(path -> path.getFileName().toString().endsWith(".tmp")),
                    "No temporary storage file may remain in the data directory");
        }
    }

    private void assertFieldRejected(
            ObjectMapper mapper,
            Path storageFile,
            String originalContent,
            Consumer<ObjectNode> mutation) throws Exception {
        ObjectNode root = (ObjectNode) mapper.readTree(originalContent);
        mutation.accept(root);
        Files.writeString(storageFile, mapper.writeValueAsString(root));

        TaskPersistenceException exception = assertThrows(
                TaskPersistenceException.class,
                () -> new JsonTaskRepository(storageFile));

        assertTrue(exception.getMessage().contains(storageFile.toString()),
                "Diagnostic message must name the storage file: " + exception.getMessage());
        assertNotNull(exception.getCause(), "Original field-conversion cause must be preserved");
    }

    private static ObjectNode firstTask(JsonNode root) {
        return (ObjectNode) root.get("tasks").get(0);
    }

    private static TaskSnapshot completedTask(UUID sessionId, String request) {
        Instant reportStartedAt = CREATED_AT.plusSeconds(1);
        Instant failedStart = CREATED_AT.plusSeconds(2);
        Instant failedEnd = CREATED_AT.plusSeconds(3);
        Instant passedStart = CREATED_AT.plusSeconds(4);
        Instant passedEnd = CREATED_AT.plusSeconds(5);
        Instant compileStart = CREATED_AT.plusSeconds(6);
        Instant compileEnd = CREATED_AT.plusSeconds(7);
        Instant completedAt = CREATED_AT.plusSeconds(8);

        TaskExecutionReport report = new TaskExecutionReport(
                CompletionReason.SUCCESS,
                List.of(
                        new TaskExecutionReport.ToolExecution(
                                Phase.WORKSPACE_RESEARCH, "read-call", "read_file", "Read service source",
                                TaskExecutionReport.ToolOutcome.SUCCEEDED, "Read 1 file.",
                                reportStartedAt, reportStartedAt.plusMillis(100)),
                        new TaskExecutionReport.ToolExecution(
                                Phase.AGENT_EXECUTION, "maven-failed", "maven", "goal=test",
                                TaskExecutionReport.ToolOutcome.FAILED, "Maven finished with BUILD FAILED.",
                                failedStart, failedEnd),
                        new TaskExecutionReport.ToolExecution(
                                Phase.AGENT_EXECUTION, "maven-passed", "maven", "goal=test, clean",
                                TaskExecutionReport.ToolOutcome.SUCCEEDED, "Maven finished with BUILD SUCCESS.",
                                passedStart, passedEnd),
                        new TaskExecutionReport.ToolExecution(
                                Phase.AGENT_EXECUTION, "maven-compile", "maven", "goal=compile",
                                TaskExecutionReport.ToolOutcome.SUCCEEDED, "Maven finished with BUILD SUCCESS.",
                                compileStart, compileEnd)
                ),
                List.of(new TaskExecutionReport.FileChange(
                        Phase.AGENT_EXECUTION,
                        TaskExecutionReport.ChangeType.UPDATED,
                        "src/main/java/demo/Service.java",
                        passedEnd
                )),
                List.of(
                        new TaskExecutionReport.ValidationResult(
                                Phase.AGENT_EXECUTION, "maven", "goal=test", ValidationStatus.FAILED,
                                1, false, "BUILD FAILED", failedStart, failedEnd),
                        new TaskExecutionReport.ValidationResult(
                                Phase.AGENT_EXECUTION, "maven", "goal=test, clean", ValidationStatus.PASSED,
                                0, true, "BUILD SUCCESS", passedStart, passedEnd),
                        new TaskExecutionReport.ValidationResult(
                                Phase.AGENT_EXECUTION, "maven", "goal=compile", ValidationStatus.PASSED,
                                0, false, "BUILD SUCCESS", compileStart, compileEnd)
                ),
                List.of(),
                reportStartedAt,
                completedAt
        );
        AgentPlan plan = new AgentPlan(
                List.of(new AgentPlan.Step(1, "Update the service implementation"),
                        new AgentPlan.Step(2, "Run the focused Maven tests")),
                List.of("src/main/java/demo/Service.java", "src/test/java/demo/ServiceTest.java")
        );
        return new TaskSnapshot(
                UUID.randomUUID(), sessionId, RunMode.AGENT, request, TaskState.COMPLETED,
                "The service implementation and its tests were inspected.",
                List.of("list_directory", "read_file"), plan, Boolean.TRUE,
                "The service was updated and the Maven test suite passed.", null,
                report, CREATED_AT, completedAt.plusSeconds(1)
        );
    }

    private static TaskSnapshot inProgressTask(UUID id, UUID sessionId, String request, Instant updatedAt) {
        return new TaskSnapshot(
                id, sessionId, RunMode.PLAN, request, TaskState.RESEARCHING,
                null, List.of(), null, null, null, null,
                TaskExecutionReport.inProgress(CREATED_AT), CREATED_AT, updatedAt
        );
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("Failed to read test fixture " + file, exception);
        }
    }
}
