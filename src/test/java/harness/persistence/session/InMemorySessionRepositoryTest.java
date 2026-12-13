package harness.persistence.session;

import harness.application.session.ChatSession;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InMemorySessionRepositoryTest {

    private final ModelSettings modelSettings = ModelSettings.defaultsFor(ModelProvider.POLYSTRATA);

    @Test
    void shouldSaveFindListAndDeleteSessions() {
        InMemorySessionRepository repository = new InMemorySessionRepository();
        ChatSession first = ChatSession.create(Path.of("workspace-1"), modelSettings);
        ChatSession second = ChatSession.create(RunMode.PLAN, Path.of("workspace-2"), modelSettings);

        repository.save(first);
        repository.save(second);

        assertTrue(repository.findById(first.id()).isPresent());
        assertEquals(2, repository.findAll().size());
        assertTrue(repository.deleteById(first.id()));
        assertFalse(repository.deleteById(first.id()));
        assertEquals(1, repository.findAll().size());
        assertEquals(second.id(), repository.findAll().getFirst().id());
    }

    @Test
    void shouldReplaceExistingSessionWithSameId() {
        InMemorySessionRepository repository = new InMemorySessionRepository();
        ChatSession original = ChatSession.create(Path.of("workspace"), modelSettings);
        ChatSession updated = original.withTitle("Updated title");

        repository.save(original);
        repository.save(updated);

        assertEquals(1, repository.findAll().size());
        assertEquals("Updated title", repository.findById(original.id()).orElseThrow().title());
    }
}
