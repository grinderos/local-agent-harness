package harness.application.chat;

import harness.agent.context.ContextLimitExceededException;
import harness.agent.context.ContextManager;
import harness.api.ChatClient;
import harness.application.session.ChatSession;
import harness.application.session.SessionService;
import harness.config.AppConfig;
import harness.config.RunMode;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.persistence.session.InMemorySessionRepository;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ChatServiceContextManagerTest {

    @Test
    void shouldRejectOversizedChatHistoryBeforePersistingTheNewMessageOrCallingTheProvider() {
        AppConfig config = AppConfig.fromEnvironment(Map.of(), Path.of("workspace"));
        SessionService sessions = new SessionService(new InMemorySessionRepository(), config);
        ChatSession session = sessions.createSession(RunMode.CHAT);
        AtomicInteger providerCalls = new AtomicInteger();
        AtomicInteger modelCalls = new AtomicInteger();
        ChatClient client = new ChatClient() {
            @Override
            public String model() {
                return "test-model";
            }

            @Override
            public ChatResponse chat(ChatRequest request) throws IOException {
                modelCalls.incrementAndGet();
                return new ChatResponse(model(), ChatMessage.assistant("unused"), true);
            }
        };
        ChatService chat = new ChatService(
                sessions,
                settings -> {
                    providerCalls.incrementAndGet();
                    return client;
                },
                event -> { },
                new ContextManager(256, 128)
        );

        assertThrows(
                ContextLimitExceededException.class,
                () -> chat.sendMessage(session.id(), "x".repeat(1_000))
        );

        assertEquals(1, providerCalls.get());
        assertEquals(0, modelCalls.get());
        assertEquals(0, sessions.getSession(session.id()).messages().size());
    }
}
