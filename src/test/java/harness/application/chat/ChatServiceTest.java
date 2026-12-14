package harness.application.chat;

import harness.api.ChatClient;
import harness.application.event.ApplicationEvent;
import harness.application.event.ChatCompletedEvent;
import harness.application.event.ChatFailedEvent;
import harness.application.event.ChatStartedEvent;
import harness.application.session.ChatSession;
import harness.application.session.SessionService;
import harness.config.AppConfig;
import harness.config.RunMode;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.model.FunctionCall;
import harness.model.ToolCall;
import harness.persistence.session.InMemorySessionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ChatServiceTest {

    private SessionService sessionService;
    private InMemorySessionRepository repository;
    private List<ApplicationEvent> events;

    @BeforeEach
    void setUp() {
        AppConfig config = AppConfig.fromEnvironment(Map.of(), Path.of("workspace"));
        repository = new InMemorySessionRepository();
        sessionService = new SessionService(repository, config);
        events = new ArrayList<>();
    }

    @Test
    void shouldSendMultiTurnChatAndPersistBothMessagesWithoutTools() throws IOException {
        FakeChatClient client = new FakeChatClient(ChatMessage.assistant("Hello back!"));
        AtomicInteger factoryCalls = new AtomicInteger();
        ChatService chatService = new ChatService(
                sessionService,
                settings -> {
                    factoryCalls.incrementAndGet();
                    return client;
                },
                events::add
        );
        ChatSession session = sessionService.createSession();

        ChatMessage firstAnswer = chatService.sendMessage(session.id(), "Hello");
        ChatMessage secondAnswer = chatService.sendMessage(session.id(), "Follow-up");

        assertEquals("Hello back!", firstAnswer.content());
        assertEquals("Hello back!", secondAnswer.content());
        assertEquals(1, factoryCalls.get(), "Client should be cached for the same model settings");
        assertEquals(2, client.requests.size());

        ChatRequest firstRequest = client.requests.get(0);
        assertEquals(client.model(), firstRequest.model());
        assertEquals(List.of(ChatMessage.user("Hello")), firstRequest.messages());
        assertFalse(firstRequest.stream());
        assertEquals(List.of(), firstRequest.tools());

        ChatRequest secondRequest = client.requests.get(1);
        assertEquals(3, secondRequest.messages().size());
        assertEquals("Hello", secondRequest.messages().get(0).content());
        assertEquals("Hello back!", secondRequest.messages().get(1).content());
        assertEquals("Follow-up", secondRequest.messages().get(2).content());

        ChatSession updated = sessionService.getSession(session.id());
        assertEquals(4, updated.messages().size());
        assertInstanceOf(ChatStartedEvent.class, events.get(0));
        assertInstanceOf(ChatCompletedEvent.class, events.get(1));
        assertInstanceOf(ChatStartedEvent.class, events.get(2));
        assertInstanceOf(ChatCompletedEvent.class, events.get(3));
    }

    @Test
    void shouldRejectRequestsOutsideChatMode() {
        ChatSession session = sessionService.createSession(RunMode.PLAN);
        ChatService chatService = new ChatService(
                sessionService,
                settings -> new FakeChatClient(ChatMessage.assistant("unused")),
                events::add
        );

        assertThrows(IllegalStateException.class, () -> chatService.sendMessage(session.id(), "Inspect project"));
        assertEquals(1, events.size());
        assertInstanceOf(ChatFailedEvent.class, events.getFirst());
        assertEquals(0, sessionService.getSession(session.id()).messages().size());
    }

    @Test
    void shouldRejectEmptyMessage() {
        ChatSession session = sessionService.createSession();
        ChatService chatService = new ChatService(sessionService, settings -> new FakeChatClient());

        assertThrows(IllegalArgumentException.class, () -> chatService.sendMessage(session.id(), "  "));
        assertEquals(0, sessionService.getSession(session.id()).messages().size());
    }

    @Test
    void shouldNeverExecuteToolCallsReturnedInChatMode() {
        ChatMessage toolCallMessage = new ChatMessage(
                "assistant",
                null,
                null,
                null,
                null,
                List.of(new ToolCall("call-1", new FunctionCall(0, "write_file", Map.of())))
        );
        FakeChatClient client = new FakeChatClient(toolCallMessage);
        ChatSession session = sessionService.createSession();
        ChatService chatService = new ChatService(sessionService, settings -> client, events::add);

        assertThrows(IOException.class, () -> chatService.sendMessage(session.id(), "Write a file"));
        assertEquals(1, sessionService.getSession(session.id()).messages().size());
        assertInstanceOf(ChatStartedEvent.class, events.get(0));
        assertInstanceOf(ChatFailedEvent.class, events.get(1));
    }

    @Test
    void shouldKeepUserMessageAndPublishFailureWhenProviderFails() {
        FakeChatClient client = new FakeChatClient(new IOException("Connection refused"));
        ChatSession session = sessionService.createSession();
        ChatService chatService = new ChatService(sessionService, settings -> client, events::add);

        assertThrows(IOException.class, () -> chatService.sendMessage(session.id(), "Hello"));

        assertEquals(1, sessionService.getSession(session.id()).messages().size());
        assertEquals("Hello", sessionService.getSession(session.id()).messages().getFirst().content());
        assertInstanceOf(ChatStartedEvent.class, events.get(0));
        assertInstanceOf(ChatFailedEvent.class, events.get(1));
    }

    @Test
    void shouldRejectConcurrentRequestForSameSession() throws IOException {
        // This is a lightweight guard test for the in-flight-session policy.
        BlockingChatClient client = new BlockingChatClient();
        ChatSession session = sessionService.createSession();
        ChatService chatService = new ChatService(sessionService, settings -> client);

        Thread requestThread = new Thread(() -> {
            try {
                chatService.sendMessage(session.id(), "First request");
            } catch (IOException exception) {
                throw new RuntimeException(exception);
            }
        });
        requestThread.start();
        client.awaitRequestStarted();

        assertThrows(IllegalStateException.class, () -> chatService.sendMessage(session.id(), "Second request"));

        client.release();
        try {
            requestThread.join();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting for request thread", exception);
        }
    }

    private static class FakeChatClient implements ChatClient {

        private final List<ChatRequest> requests = new ArrayList<>();
        private final Object responseOrException;

        private FakeChatClient(ChatMessage response) {
            this.responseOrException = response;
        }

        private FakeChatClient(IOException exception) {
            this.responseOrException = exception;
        }

        private FakeChatClient() {
            this.responseOrException = ChatMessage.assistant("unused");
        }

        @Override
        public String model() {
            return "fake-model";
        }

        @Override
        public ChatResponse chat(ChatRequest request) throws IOException {
            requests.add(request);
            if (responseOrException instanceof IOException exception) {
                throw exception;
            }
            return new ChatResponse(model(), (ChatMessage) responseOrException, true);
        }
    }

    private static class BlockingChatClient implements ChatClient {

        private final java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
        private final java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);

        @Override
        public String model() {
            return "blocking-model";
        }

        @Override
        public ChatResponse chat(ChatRequest request) throws IOException {
            started.countDown();
            try {
                if (!release.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                    throw new IOException("Timed out waiting for test release");
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted", exception);
            }
            return new ChatResponse(model(), ChatMessage.assistant("done"), true);
        }

        private void awaitRequestStarted() {
            try {
                if (!started.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                    throw new AssertionError("Chat request did not start");
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting for request", exception);
            }
        }

        private void release() {
            release.countDown();
        }
    }
}
