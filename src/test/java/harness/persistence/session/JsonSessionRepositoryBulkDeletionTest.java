package harness.persistence.session;

import harness.application.session.ChatSession;
import harness.application.session.SessionService;
import harness.config.AppConfig;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonSessionRepositoryBulkDeletionTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void shouldPersistBulkDeletionAndKeepTheRetainedSession() {
        Path storage = temporaryDirectory.resolve("sessions.json");
        JsonSessionRepository repository = new JsonSessionRepository(storage);
        AppConfig config = AppConfig.fromEnvironment(Map.of(), temporaryDirectory);
        SessionService sessionService = new SessionService(repository, config);
        ModelSettings settings = ModelSettings.defaultsFor(ModelProvider.OLLAMA);

        ChatSession retained = sessionService.createSession(RunMode.CHAT, temporaryDirectory, settings);
        ChatSession deletedPlan = sessionService.createSession(RunMode.PLAN, temporaryDirectory, settings);
        ChatSession deletedAgent = sessionService.createSession(RunMode.AGENT, temporaryDirectory, settings);

        assertEquals(2, repository.deleteAllExcept(retained.id()).size());

        JsonSessionRepository restartedRepository = new JsonSessionRepository(storage);
        assertEquals(1, restartedRepository.findAll().size());
        assertEquals(retained.id(), restartedRepository.findAll().getFirst().id());
        assertTrue(restartedRepository.findById(deletedPlan.id()).isEmpty());
        assertTrue(restartedRepository.findById(deletedAgent.id()).isEmpty());
    }
}
