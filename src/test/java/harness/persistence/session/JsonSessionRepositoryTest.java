package harness.persistence.session;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import harness.agent.planning.AgentPlan;
import harness.application.session.ChatSession;
import harness.application.session.SessionPlanState;
import harness.config.AppConfig;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.model.ChatMessage;
import harness.model.FunctionCall;
import harness.model.ToolCall;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonSessionRepositoryTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void shouldPersistAndRestoreCompleteSessionIncludingConversationAndApprovedPlan() throws Exception {
        Path storageFile = temporaryDirectory.resolve("sessions.json");
        String apiKeyValue = "actual-api-key-value-that-must-not-be-persisted";
        ModelSettings modelSettings = AppConfig.fromEnvironment(Map.of(
                "HARNESS_PROVIDER", "polystrata",
                "HARNESS_ENDPOINT", "http://127.0.0.1:8080/v1/chat/completions",
                "HARNESS_MODEL", "test-model",
                "HARNESS_API_KEY_ENV", "TEST_PROVIDER_API_KEY",
                "TEST_PROVIDER_API_KEY", apiKeyValue
        ), temporaryDirectory).defaultModelSettings();
        AgentPlan plan = new AgentPlan(
                List.of(new AgentPlan.Step(1, "Update the service and run focused tests")),
                List.of("src/main/java/demo/Service.java")
        );
        SessionPlanState approvedPlan = SessionPlanState.draft(
                "Update the service",
                plan,
                "The service implementation and its tests were inspected.",
                List.of("read_file", "search_in_files")
        ).approve().withApprovedScopeExtension(
                List.of("src/test/java/demo/ServiceTest.java"),
                "The focused test file is required for verification"
        );

        ChatSession original = ChatSession.create(RunMode.AGENT, Path.of("workspace"), modelSettings)
                .withTitle("Persistent session")
                .appendMessage(ChatMessage.user("Please update the service"))
                .appendMessage(new ChatMessage(
                        "assistant",
                        null,
                        "Inspecting the implementation before proposing changes.",
                        null,
                        null,
                        List.of(new ToolCall("call-1", new FunctionCall(
                                0,
                                "read_file",
                                Map.of("path", "src/main/java/demo/Service.java")
                        )))
                ))
                .appendMessage(ChatMessage.tool("read_file", "call-1", "class Service { }"))
                .withPlanState(approvedPlan);

        JsonSessionRepository firstProcess = new JsonSessionRepository(storageFile);
        firstProcess.save(original);

        JsonSessionRepository restartedProcess = new JsonSessionRepository(storageFile);
        ChatSession restored = restartedProcess.findById(original.id()).orElseThrow();

        assertEquals(original, restored);
        assertEquals(RunMode.AGENT, restored.mode());
        assertEquals(original.workspace(), restored.workspace());
        assertEquals(modelSettings, restored.modelSettings());
        assertEquals(original.messages(), restored.messages());
        assertEquals(approvedPlan, restored.planState());
        assertEquals(approvedPlan.approvedRevision(), restored.planState().approvedRevision());

        String json = Files.readString(storageFile);
        assertEquals(1, new ObjectMapper().readTree(json).path("schemaVersion").intValue());
        assertTrue(json.contains("TEST_PROVIDER_API_KEY"));
        assertFalse(json.contains(apiKeyValue));
    }

    @Test
    void shouldKeepMostRecentlySavedSessionFirstAfterRestartWhenTimestampsAreEqual() {
        Path storageFile = temporaryDirectory.resolve("sessions.json");
        JsonSessionRepository repository = new JsonSessionRepository(storageFile);
        Instant timestamp = Instant.parse("2026-12-14T10:00:00Z");
        ModelSettings settings = ModelSettings.defaultsFor(ModelProvider.OLLAMA);
        ChatSession first = new ChatSession(
                UUID.randomUUID(), "First", RunMode.CHAT, Path.of("workspace"),
                settings, List.of(), timestamp, timestamp
        );
        ChatSession second = new ChatSession(
                UUID.randomUUID(), "Second", RunMode.PLAN, Path.of("workspace"),
                settings, List.of(), timestamp, timestamp
        );

        repository.save(first);
        repository.save(second);
        assertEquals(second.id(), repository.findAll().getFirst().id());

        JsonSessionRepository restarted = new JsonSessionRepository(storageFile);
        assertEquals(second.id(), restarted.findAll().getFirst().id());

        restarted.save(first);
        JsonSessionRepository restartedAgain = new JsonSessionRepository(storageFile);
        assertEquals(first.id(), restartedAgain.findAll().getFirst().id());
    }

    @Test
    void shouldPersistSessionDeletion() {
        Path storageFile = temporaryDirectory.resolve("sessions.json");
        JsonSessionRepository repository = new JsonSessionRepository(storageFile);
        ChatSession session = ChatSession.create(
                RunMode.CHAT,
                Path.of("workspace"),
                ModelSettings.defaultsFor(ModelProvider.OLLAMA)
        );
        repository.save(session);

        assertTrue(repository.deleteById(session.id()));
        assertFalse(repository.deleteById(session.id()));

        JsonSessionRepository restarted = new JsonSessionRepository(storageFile);
        assertTrue(restarted.findById(session.id()).isEmpty());
        assertTrue(restarted.findAll().isEmpty());
    }

    @Test
    void shouldStartWithNoSessionsWhenStorageFileDoesNotExist() {
        JsonSessionRepository repository = new JsonSessionRepository(temporaryDirectory.resolve("missing.json"));

        assertTrue(repository.findAll().isEmpty());
    }

    @Test
    void shouldRejectUnsupportedSchemaVersionInsteadOfStartingWithEmptySessions() throws Exception {
        Path storageFile = temporaryDirectory.resolve("sessions.json");
        Files.writeString(storageFile, "{\"schemaVersion\":999,\"sessions\":[]}");

        SessionPersistenceException exception = assertThrows(
                SessionPersistenceException.class,
                () -> new JsonSessionRepository(storageFile)
        );

        assertTrue(exception.getMessage().contains("Unsupported session storage schema version"));
    }

    @Test
    void shouldRejectMalformedJsonInsteadOfSilentlyDiscardingSessionHistory() throws Exception {
        Path storageFile = temporaryDirectory.resolve("sessions.json");
        Files.writeString(storageFile, "{not-json");

        assertThrows(SessionPersistenceException.class, () -> new JsonSessionRepository(storageFile));
    }

    @Test
    void shouldRejectDuplicateSessionIdsInStorage() throws Exception {
        Path storageFile = temporaryDirectory.resolve("sessions.json");
        JsonSessionRepository writer = new JsonSessionRepository(storageFile);
        ChatSession session = ChatSession.create(
                RunMode.CHAT,
                Path.of("workspace"),
                ModelSettings.defaultsFor(ModelProvider.OLLAMA)
        );
        writer.save(session);

        ObjectMapper mapper = new ObjectMapper();
        JsonNode root = mapper.readTree(Files.readString(storageFile));
        ArrayNode storedSessions = (ArrayNode) root.get("sessions");
        storedSessions.add(storedSessions.get(0).deepCopy());
        Files.writeString(storageFile, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(root));

        assertThrows(SessionPersistenceException.class, () -> new JsonSessionRepository(storageFile));
    }

    @Test
    void shouldRejectEmptyOrWhitespaceOnlyStorageFile() throws Exception {
        Path storageFile = temporaryDirectory.resolve("sessions.json");

        Files.writeString(storageFile, "");
        assertThrows(SessionPersistenceException.class, () -> new JsonSessionRepository(storageFile));

        Files.writeString(storageFile, "   \n\t ");
        assertThrows(SessionPersistenceException.class, () -> new JsonSessionRepository(storageFile));

        assertTrue(Files.exists(storageFile), "A rejected storage file must not be deleted");
    }

    @Test
    void shouldRejectNullRootAndWrongRootType() throws Exception {
        Path storageFile = temporaryDirectory.resolve("sessions.json");

        for (String content : List.of("null", "[1,2,3]", "42", "\"text\"")) {
            Files.writeString(storageFile, content);

            SessionPersistenceException exception = assertThrows(
                    SessionPersistenceException.class,
                    () -> new JsonSessionRepository(storageFile),
                    "Content must not load silently as an empty store: " + content);
            assertTrue(exception.getMessage().contains(storageFile.toString()),
                    "Diagnostic message must name the storage file: " + exception.getMessage());
        }
    }

    @Test
    void shouldRejectMissingOrNullSessionsArray() throws Exception {
        Path storageFile = temporaryDirectory.resolve("sessions.json");

        Files.writeString(storageFile, "{\"schemaVersion\":1}");
        SessionPersistenceException exception = assertThrows(
                SessionPersistenceException.class,
                () -> new JsonSessionRepository(storageFile));
        assertTrue(exception.getMessage().contains("does not contain a sessions array"));

        Files.writeString(storageFile, "{\"schemaVersion\":1,\"sessions\":null}");
        assertThrows(SessionPersistenceException.class, () -> new JsonSessionRepository(storageFile));
    }

    @Test
    void shouldRejectNullSessionElement() throws Exception {
        Path storageFile = temporaryDirectory.resolve("sessions.json");
        Files.writeString(storageFile, "{\"schemaVersion\":1,\"sessions\":[null]}");

        SessionPersistenceException exception = assertThrows(
                SessionPersistenceException.class,
                () -> new JsonSessionRepository(storageFile));

        assertTrue(exception.getMessage().contains("contains a null session"));
    }

    @Test
    void shouldRejectMissingOrZeroSchemaVersion() throws Exception {
        Path storageFile = temporaryDirectory.resolve("sessions.json");

        Files.writeString(storageFile, "{\"sessions\":[]}");
        SessionPersistenceException exception = assertThrows(
                SessionPersistenceException.class,
                () -> new JsonSessionRepository(storageFile));
        assertTrue(exception.getMessage().contains("Unsupported session storage schema version"));

        Files.writeString(storageFile, "{\"schemaVersion\":0,\"sessions\":[]}");
        assertThrows(SessionPersistenceException.class, () -> new JsonSessionRepository(storageFile));
    }

    @Test
    void shouldRejectInvalidSessionFieldsWithOriginalCause() throws Exception {
        Path storageFile = temporaryDirectory.resolve("sessions.json");
        JsonSessionRepository writer = new JsonSessionRepository(storageFile);
        writer.save(sessionWithApprovedPlan());

        ObjectMapper mapper = new ObjectMapper();
        String original = Files.readString(storageFile);

        assertFieldRejected(mapper, storageFile, original, root -> firstSession(root).put("id", "not-a-uuid"));
        assertFieldRejected(mapper, storageFile, original, root -> firstSession(root).put("mode", "NOT_A_MODE"));
        assertFieldRejected(mapper, storageFile, original, root -> firstSession(root).put("workspace", "bad\u0000path"));
        assertFieldRejected(mapper, storageFile, original, root -> firstSession(root).put("createdAt", "yesterday"));
        assertFieldRejected(mapper, storageFile, original, root -> firstSession(root).put("updatedAt", "yesterday"));
        assertFieldRejected(mapper, storageFile, original, root ->
                nested(firstSession(root), "modelSettings").put("connectTimeout", "soon"));
        assertFieldRejected(mapper, storageFile, original, root ->
                nested(firstSession(root), "modelSettings").put("endpoint", "not a valid endpoint"));
        assertFieldRejected(mapper, storageFile, original, root ->
                nested(firstSession(root), "planState").put("status", "NOT_A_STATUS"));
    }

    @Test
    void shouldRejectDirectoryAsStorageFile() throws Exception {
        Path directory = Files.createDirectory(temporaryDirectory.resolve("sessions.json"));

        SessionPersistenceException exception = assertThrows(
                SessionPersistenceException.class,
                () -> new JsonSessionRepository(directory));

        assertTrue(exception.getMessage().contains("not a regular file"));
        assertTrue(exception.getMessage().contains(directory.toString()));
    }

    @Test
    void shouldPreserveStorageFileContentWhenLoadingFails() throws Exception {
        Path storageFile = temporaryDirectory.resolve("sessions.json");
        String unsupportedDocument = "{\"schemaVersion\":999,\"sessions\":[]}";
        Files.writeString(storageFile, unsupportedDocument);

        assertThrows(SessionPersistenceException.class, () -> new JsonSessionRepository(storageFile));

        assertEquals(unsupportedDocument, Files.readString(storageFile),
                "A rejected storage document must not be overwritten or deleted");
    }

    @Test
    void shouldRestoreInMemoryStateWhenSaveFailsBecauseParentPathIsBlocked() throws Exception {
        Path blockingFile = temporaryDirectory.resolve("not-a-directory");
        Files.writeString(blockingFile, "This file prevents creation of a child directory.");
        JsonSessionRepository repository = new JsonSessionRepository(blockingFile.resolve("sessions.json"));
        ChatSession session = ChatSession.create(
                RunMode.CHAT,
                Path.of("workspace"),
                ModelSettings.defaultsFor(ModelProvider.OLLAMA));

        SessionPersistenceException exception = assertThrows(
                SessionPersistenceException.class,
                () -> repository.save(session));

        assertTrue(exception.getMessage().contains("Failed to save session storage"),
                "Save failure must report the storage file: " + exception.getMessage());
        assertTrue(repository.findById(session.id()).isEmpty(),
                "A failed disk write must not leave the repository's in-memory state ahead of disk");
        assertFalse(Files.exists(blockingFile.resolve("sessions.json")));
    }

    @Test
    void shouldRemoveTemporaryFileAfterSuccessfulSave() throws Exception {
        Path storageFile = temporaryDirectory.resolve("sessions.json");
        JsonSessionRepository repository = new JsonSessionRepository(storageFile);
        repository.save(session(UUID.randomUUID(), "Session", Instant.parse("2026-12-20T10:00:00Z")));

        assertNoTemporaryFiles();
        assertEquals(1, new ObjectMapper().readTree(Files.readString(storageFile))
                .path("schemaVersion").intValue());
    }

    @Test
    void shouldRollBackSaveAndPreservePreviousSnapshotWhenAtomicReplaceFails() throws Exception {
        Path storageFile = temporaryDirectory.resolve("sessions.json");
        Path backupFile = temporaryDirectory.resolve("sessions.json.bak");
        JsonSessionRepository repository = new JsonSessionRepository(storageFile);
        Instant timestamp = Instant.parse("2026-12-20T10:00:00Z");
        ChatSession saved = session(UUID.randomUUID(), "Original session", timestamp);
        repository.save(saved);
        String successfulSnapshot = Files.readString(storageFile);

        Files.move(storageFile, backupFile);
        Files.createDirectory(storageFile);
        ChatSession renamed = session(saved.id(), "Renamed session", timestamp.plusSeconds(60));

        SessionPersistenceException exception = assertThrows(
                SessionPersistenceException.class, () -> repository.save(renamed));

        assertTrue(exception.getMessage().contains("Failed to save session storage"), exception.getMessage());
        assertTrue(exception.getMessage().contains(storageFile.toString()), exception.getMessage());
        assertNotNull(exception.getCause(), "File-system cause must be preserved");
        assertEquals(saved, repository.findById(saved.id()).orElseThrow(),
                "A failed save must restore the previous session snapshot");
        assertEquals(successfulSnapshot, Files.readString(backupFile),
                "The last successful snapshot must not be modified by a failed write");
        assertTrue(Files.isDirectory(storageFile),
                "The failed atomic replace must not destroy the target path");
        assertNoTemporaryFiles();

        Files.delete(storageFile);
        Files.move(backupFile, storageFile);
        repository.save(session(UUID.randomUUID(), "Later session", timestamp.plusSeconds(120)));

        JsonSessionRepository restarted = new JsonSessionRepository(storageFile);
        assertEquals(2, restarted.findAll().size(),
                "Subsequent saves must work after the storage path was repaired");
    }

    @Test
    void shouldRollBackDeleteAndKeepOrderingWhenAtomicReplaceFails() throws Exception {
        Path storageFile = temporaryDirectory.resolve("sessions.json");
        Path backupFile = temporaryDirectory.resolve("sessions.json.bak");
        JsonSessionRepository repository = new JsonSessionRepository(storageFile);
        Instant timestamp = Instant.parse("2026-12-20T10:00:00Z");
        ChatSession first = session(UUID.randomUUID(), "First session", timestamp);
        ChatSession second = session(UUID.randomUUID(), "Second session", timestamp);
        repository.save(first);
        repository.save(second);
        assertEquals(List.of(second.id(), first.id()), ids(repository.findAll()));

        Files.move(storageFile, backupFile);
        Files.createDirectory(storageFile);

        SessionPersistenceException exception = assertThrows(
                SessionPersistenceException.class, () -> repository.deleteById(first.id()));

        assertTrue(exception.getMessage().contains("Failed to save session storage"), exception.getMessage());
        assertNotNull(exception.getCause(), "File-system cause must be preserved");
        assertEquals(List.of(second.id(), first.id()), ids(repository.findAll()),
                "A failed delete must restore both the session and its save order");
        assertNoTemporaryFiles();

        Files.delete(storageFile);
        Files.move(backupFile, storageFile);
        assertTrue(repository.deleteById(second.id()));
        assertEquals(List.of(first.id()), ids(repository.findAll()));

        JsonSessionRepository restarted = new JsonSessionRepository(storageFile);
        assertEquals(List.of(first.id()), ids(restarted.findAll()));
    }

    @Test
    void shouldRollBackBulkDeletionAndKeepOrderingWhenAtomicReplaceFails() throws Exception {
        Path storageFile = temporaryDirectory.resolve("sessions.json");
        Path backupFile = temporaryDirectory.resolve("sessions.json.bak");
        JsonSessionRepository repository = new JsonSessionRepository(storageFile);
        Instant timestamp = Instant.parse("2026-12-20T10:00:00Z");
        ChatSession first = session(UUID.randomUUID(), "First session", timestamp);
        ChatSession second = session(UUID.randomUUID(), "Second session", timestamp);
        repository.save(first);
        repository.save(second);

        Files.move(storageFile, backupFile);
        Files.createDirectory(storageFile);

        SessionPersistenceException exception = assertThrows(
                SessionPersistenceException.class, () -> repository.deleteAllExcept(first.id()));

        assertTrue(exception.getMessage().contains("Failed to save session storage"), exception.getMessage());
        assertNotNull(exception.getCause(), "File-system cause must be preserved");
        assertEquals(List.of(second.id(), first.id()), ids(repository.findAll()),
                "A failed bulk deletion must restore every removed session with its save order");
        assertTrue(Files.isDirectory(storageFile), "The failed atomic replace must not destroy the target path");
        assertNoTemporaryFiles();

        Files.delete(storageFile);
        Files.move(backupFile, storageFile);
        assertEquals(List.of(second.id()), ids(repository.deleteAllExcept(first.id())),
                "Bulk deletion must work again after the storage path was repaired");

        JsonSessionRepository restarted = new JsonSessionRepository(storageFile);
        assertEquals(List.of(first.id()), ids(restarted.findAll()));
    }

    private static ChatSession session(UUID id, String title, Instant timestamp) {
        return new ChatSession(
                id,
                title,
                RunMode.CHAT,
                Path.of("workspace"),
                ModelSettings.defaultsFor(ModelProvider.OLLAMA),
                List.of(),
                timestamp,
                timestamp
        );
    }

    private static List<UUID> ids(List<ChatSession> sessions) {
        return sessions.stream().map(ChatSession::id).toList();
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

        SessionPersistenceException exception = assertThrows(
                SessionPersistenceException.class,
                () -> new JsonSessionRepository(storageFile));

        assertTrue(exception.getMessage().contains(storageFile.toString()),
                "Diagnostic message must name the storage file: " + exception.getMessage());
        assertNotNull(exception.getCause(), "Original field-conversion cause must be preserved");
    }

    private static ChatSession sessionWithApprovedPlan() {
        ModelSettings modelSettings = ModelSettings.defaultsFor(ModelProvider.OLLAMA);
        AgentPlan plan = new AgentPlan(
                List.of(new AgentPlan.Step(1, "Update the service and run focused tests")),
                List.of("src/main/java/demo/Service.java")
        );
        SessionPlanState approvedPlan = SessionPlanState.draft(
                "Update the service",
                plan,
                "The service implementation and its tests were inspected.",
                List.of("read_file", "search_in_files")
        ).approve();
        return ChatSession.create(RunMode.AGENT, Path.of("workspace"), modelSettings)
                .withTitle("Audit session")
                .appendMessage(ChatMessage.user("Please update the service"))
                .withPlanState(approvedPlan);
    }

    private static ObjectNode firstSession(JsonNode root) {
        return (ObjectNode) root.get("sessions").get(0);
    }

    private static ObjectNode nested(ObjectNode parent, String field) {
        return (ObjectNode) parent.get(field);
    }
}
