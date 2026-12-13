package harness.application.session;

import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.model.ChatMessage;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ChatSessionTest {

    private final ModelSettings modelSettings = ModelSettings.defaultsFor(ModelProvider.POLYSTRATA);

    @Test
    void shouldCreateChatSessionWithDefaultModeAndEmptyHistory() {
        ChatSession session = ChatSession.create(Path.of("workspace"), modelSettings);

        assertEquals(RunMode.CHAT, session.mode());
        assertEquals("New session", session.title());
        assertEquals(List.of(), session.messages());
        assertEquals(Path.of("workspace").toAbsolutePath().normalize(), session.workspace());
    }

    @Test
    void shouldReturnUpdatedCopyWhenAppendingMessageOrChangingSettings() {
        ChatSession original = ChatSession.create(Path.of("workspace"), modelSettings);

        ChatSession updated = original
                .appendMessage(ChatMessage.user("Hello"))
                .withMode(RunMode.PLAN)
                .withTitle("Project analysis");

        assertNotSame(original, updated);
        assertEquals(List.of(), original.messages());
        assertEquals(1, updated.messages().size());
        assertEquals(RunMode.CHAT, original.mode());
        assertEquals(RunMode.PLAN, updated.mode());
        assertEquals("Project analysis", updated.title());
        assertEquals(original.id(), updated.id());
    }

    @Test
    void shouldDefensivelyCopyMessageHistory() {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(ChatMessage.user("Initial"));

        java.time.Instant now = java.time.Instant.now();
        ChatSession session = new ChatSession(
                java.util.UUID.randomUUID(),
                "Test session",
                RunMode.CHAT,
                Path.of("workspace"),
                modelSettings,
                messages,
                now,
                now
        );
        messages.add(ChatMessage.user("Must not appear"));

        assertEquals(1, session.messages().size());
        assertThrows(UnsupportedOperationException.class,
                () -> session.messages().add(ChatMessage.user("Not allowed")));
    }
}
