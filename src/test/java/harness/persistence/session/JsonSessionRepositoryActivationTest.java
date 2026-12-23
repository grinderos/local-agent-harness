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

class JsonSessionRepositoryActivationTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void shouldRestoreTheMostRecentlyActivatedSessionAfterRepositoryRestart() {
        Path storage = temporaryDirectory.resolve("sessions.json");
        JsonSessionRepository repository = new JsonSessionRepository(storage);
        AppConfig config = AppConfig.fromEnvironment(Map.of(), temporaryDirectory);
        SessionService sessionService = new SessionService(repository, config);
        ModelSettings settings = ModelSettings.defaultsFor(ModelProvider.OLLAMA);

        ChatSession first = sessionService.createSession(RunMode.CHAT, temporaryDirectory, settings);
        ChatSession second = sessionService.createSession(RunMode.PLAN, temporaryDirectory, settings);
        sessionService.markActive(first.id());

        JsonSessionRepository restartedRepository = new JsonSessionRepository(storage);

        assertEquals(first.id(), restartedRepository.findAll().getFirst().id());
        assertEquals(2, restartedRepository.findAll().size());
        assertEquals(second.id(), restartedRepository.findAll().get(1).id());
    }
}
