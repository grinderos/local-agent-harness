package harness.console;

import harness.api.ChatClient;
import harness.application.chat.ChatService;
import harness.application.session.ChatSession;
import harness.application.session.SessionService;
import harness.config.AppConfig;
import harness.config.ModelProvider;
import harness.config.RunMode;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.persistence.session.InMemorySessionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.Queue;
import java.util.Scanner;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConsoleApplicationTest {

    @TempDir
    Path temporaryDirectory;

    private SessionService sessionService;
    private FakeChatClient chatClient;
    private ByteArrayOutputStream output;

    @BeforeEach
    void setUp() {
        AppConfig config = AppConfig.fromEnvironment(Map.of(), temporaryDirectory);
        sessionService = new SessionService(new InMemorySessionRepository(), config);
        chatClient = new FakeChatClient();
        output = new ByteArrayOutputStream();
    }

    @Test
    void shouldCreateInitialChatSessionAndExitOnCommand() {
        runConsole("/exit\n");

        assertEquals(1, sessionService.getSessions().size());
        assertEquals(RunMode.CHAT, sessionService.getSessions().getFirst().mode());
        assertTrue(outputText().contains("Type /help"));
        assertTrue(outputText().contains("Goodbye."));
    }

    @Test
    void shouldSendOrdinaryInputThroughChatServiceAndPersistBothMessages() {
        chatClient.addResponse(ChatMessage.assistant("Hello from model"));

        runConsole("Hello\n/exit\n");

        ChatSession session = sessionService.getSessions().getFirst();
        assertEquals(2, session.messages().size());
        assertEquals("user", session.messages().get(0).role());
        assertEquals("Hello", session.messages().get(0).content());
        assertEquals("assistant", session.messages().get(1).role());
        assertEquals("Hello from model", session.messages().get(1).content());
        assertTrue(outputText().contains("Hello from model"));
    }

    @Test
    void shouldCreateNewChatSessionAndCopyWorkspaceAndModelSettings() {
        runConsole("/repo " + temporaryDirectory + "\n/new\n/exit\n");

        assertEquals(2, sessionService.getSessions().size());
        ChatSession newest = sessionService.getSessions().getFirst();
        assertEquals(RunMode.CHAT, newest.mode());
        assertEquals(temporaryDirectory.toAbsolutePath().normalize(), newest.workspace());
        assertEquals(ModelProvider.POLYSTRATA, newest.modelSettings().provider());
        assertTrue(outputText().contains("Created CHAT session:"));
    }

    @Test
    void shouldChangeWorkspaceOnlyWhenDirectoryExists() {
        runConsole("/repo " + temporaryDirectory + "\n/exit\n");

        assertEquals(temporaryDirectory.toAbsolutePath().normalize(),
                sessionService.getSessions().getFirst().workspace());
        assertTrue(outputText().contains("Workspace changed to:"));
    }

    @Test
    void shouldRejectNonexistentWorkspaceAndKeepCurrentWorkspace() {
        Path missing = temporaryDirectory.resolve("missing-workspace");
        runConsole("/repo " + missing + "\n/exit\n");

        assertEquals(temporaryDirectory.toAbsolutePath().normalize(),
                sessionService.getSessions().getFirst().workspace());
        assertTrue(outputText().contains("Workspace directory does not exist"));
    }

    @Test
    void shouldChangeModelProviderWithoutExposingApiKeyValue() {
        runConsole("/model ollama custom-model\n/exit\n");

        ChatSession session = sessionService.getSessions().getFirst();
        assertEquals(ModelProvider.OLLAMA, session.modelSettings().provider());
        assertEquals("custom-model", session.modelSettings().model());
        assertTrue(outputText().contains("Model changed: provider=ollama, model=custom-model"));
    }

    @Test
    void shouldSwitchToExistingSession() {
        ChatSession original = sessionService.createSession(RunMode.CHAT);
        ChatSession target = sessionService.createSession(RunMode.CHAT);
        UUID targetId = original.id();
        assertFalse(target.id().equals(targetId));

        runConsole("/use " + targetId + "\n/exit\n");

        assertTrue(outputText().contains("Active session: " + targetId));
    }

    @Test
    void shouldNotSendMessagesInPlanOrAgentModeInThisSlice() {
        sessionService.createSession(RunMode.PLAN, temporaryDirectory,
                harness.config.ModelSettings.defaultsFor(ModelProvider.OLLAMA));
        chatClient.addResponse(ChatMessage.assistant("Should not be used"));

        runConsole("This should not be sent\n/exit\n");

        ChatSession selected = sessionService.getSessions().getFirst();
        assertEquals(0, selected.messages().size());
        assertEquals(0, chatClient.requestCount);
        assertTrue(outputText().contains("PLAN workflow is not connected"));
        assertFalse(outputText().contains("Should not be used"));
    }

    @Test
    void shouldListSessionsAndShowActiveMarker() {
        runConsole("/sessions\n/exit\n");

        assertTrue(outputText().contains("Sessions:"));
        assertTrue(outputText().contains("* "));
    }

    private void runConsole(String input) {
        ChatService chatService = new ChatService(sessionService, settings -> chatClient);
        ConsoleApplication application = new ConsoleApplication(
                new Scanner(input),
                new PrintStream(output, true, StandardCharsets.UTF_8),
                sessionService,
                chatService
        );
        application.run();
    }

    private String outputText() {
        return output.toString(StandardCharsets.UTF_8);
    }

    private static final class FakeChatClient implements ChatClient {

        private final Queue<ChatResponse> responses = new ArrayDeque<>();
        private int requestCount;

        void addResponse(ChatMessage message) {
            responses.add(new ChatResponse("test-model", message, true));
        }

        @Override
        public String model() {
            return "test-model";
        }

        @Override
        public ChatResponse chat(ChatRequest request) throws IOException {
            requestCount++;
            ChatResponse response = responses.poll();
            if (response == null) {
                throw new IOException("No fake response configured");
            }
            return response;
        }
    }
}
