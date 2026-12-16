package harness.application.chat;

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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatServiceConversationCompactionTest {

    @Test
    void shouldUseCompactedRequestWithoutReplacingTheStoredChatTranscript() throws IOException {
        AppConfig config = AppConfig.fromEnvironment(Map.of(), Path.of("workspace"));
        SessionService sessions = new SessionService(new InMemorySessionRepository(), config);
        ChatSession session = sessions.createSession(RunMode.CHAT);
        List<ChatMessage> originalMessages = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            ChatMessage user = ChatMessage.user("QUESTION-" + i + "-" + "q".repeat(1_000));
            ChatMessage assistant = ChatMessage.assistant("ANSWER-" + i + "-" + "a".repeat(1_000));
            originalMessages.add(user);
            originalMessages.add(assistant);
            sessions.appendMessage(session.id(), user);
            sessions.appendMessage(session.id(), assistant);
        }

        AtomicInteger summarizerCalls = new AtomicInteger();
        AtomicReference<ChatRequest> conversationRequest = new AtomicReference<>();
        ChatClient client = new ChatClient() {
            @Override
            public String model() {
                return "test-model";
            }

            @Override
            public ChatResponse chat(ChatRequest request) {
                if ("system".equals(request.messages().getFirst().role())) {
                    summarizerCalls.incrementAndGet();
                    return new ChatResponse(model(), ChatMessage.assistant(
                            "Summary of previous questions, answers, decisions and relevant observations."), true);
                }
                conversationRequest.set(request);
                return new ChatResponse(model(), ChatMessage.assistant("Answer based on compacted context"), true);
            }
        };
        ChatService chat = new ChatService(
                sessions,
                settings -> client,
                event -> { },
                new ContextManager(3_200, 1_500)
        );

        ChatMessage response = chat.sendMessage(session.id(), "CURRENT-QUESTION-" + "c".repeat(500));

        assertEquals("Answer based on compacted context", response.content());
        assertTrue(summarizerCalls.get() > 0);
        assertTrue(conversationRequest.get().messages().getFirst().content()
                .contains("Harness historical context summary"));
        assertFalse(conversationRequest.get().messages().stream()
                .anyMatch(message -> message.content() != null && message.content().startsWith("QUESTION-0-")));

        List<ChatMessage> storedMessages = sessions.getSession(session.id()).messages();
        assertEquals(originalMessages.size() + 2, storedMessages.size());
        assertEquals(originalMessages, storedMessages.subList(0, originalMessages.size()));
        assertEquals("CURRENT-QUESTION-" + "c".repeat(500), storedMessages.get(storedMessages.size() - 2).content());
        assertEquals("Answer based on compacted context", storedMessages.getLast().content());
        assertFalse(storedMessages.stream().anyMatch(message -> message.content() != null
                && message.content().contains("Harness historical context summary")));
    }
}
