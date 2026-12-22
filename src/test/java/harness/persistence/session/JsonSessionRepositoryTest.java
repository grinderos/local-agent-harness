package harness.persistence.session;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
}
