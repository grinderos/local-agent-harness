package harness.persistence.session;

import harness.application.session.ChatSession;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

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
        assertEquals(second.id(), repository.findAll().getFirst().id());
        assertTrue(repository.deleteById(first.id()));
        assertFalse(repository.deleteById(first.id()));
        assertEquals(1, repository.findAll().size());
        assertEquals(second.id(), repository.findAll().getFirst().id());
    }

    @Test
    void shouldReplaceExistingSessionWithSameIdAndMoveItToNewestPosition() {
        InMemorySessionRepository repository = new InMemorySessionRepository();
        ChatSession original = ChatSession.create(Path.of("workspace"), modelSettings);
        ChatSession other = ChatSession.create(RunMode.PLAN, Path.of("other-workspace"), modelSettings);
        ChatSession updated = original.withTitle("Updated title");

        repository.save(original);
        repository.save(other);
        repository.save(updated);

        assertEquals(2, repository.findAll().size());
        assertEquals(original.id(), repository.findAll().getFirst().id());
        assertEquals("Updated title", repository.findById(original.id()).orElseThrow().title());
    }

    @Test
    void shouldUseSaveOrderWhenSessionsHaveEqualTimestamps() {
        InMemorySessionRepository repository = new InMemorySessionRepository();
        Instant timestamp = Instant.parse("2026-12-14T10:00:00Z");
        ChatSession olderChat = new ChatSession(
                UUID.randomUUID(),
                "Older chat",
                RunMode.CHAT,
                Path.of("workspace"),
                modelSettings,
                List.of(),
                timestamp,
                timestamp
        );
        ChatSession newerPlan = new ChatSession(
                UUID.randomUUID(),
                "New plan",
                RunMode.PLAN,
                Path.of("workspace"),
                modelSettings,
                List.of(),
                timestamp,
                timestamp
        );

        repository.save(olderChat);
        repository.save(newerPlan);

        assertEquals(newerPlan.id(), repository.findAll().getFirst().id());

        // Saving an existing snapshot again must also make it the first result,
        // even when its updatedAt value is identical to the other session's value.
        repository.save(olderChat);
        assertEquals(olderChat.id(), repository.findAll().getFirst().id());
    }
}
