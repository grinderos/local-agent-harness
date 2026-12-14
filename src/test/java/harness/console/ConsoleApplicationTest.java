package harness.console;

import harness.api.ChatClient;
import harness.api.ChatClientProvider;
import harness.application.approval.ApprovalHandler;
import harness.application.chat.ChatService;
import harness.application.message.ApplicationMessageService;
import harness.application.session.ChatSession;
import harness.application.session.SessionService;
import harness.application.task.AgentTaskServiceFactory;
import harness.application.task.PlanTaskService;
import harness.application.task.TaskManager;
import harness.application.task.WorkspaceResearchService;
import harness.config.AppConfig;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.console.approval.ConsoleApprovalHandler;
import harness.execution.CommandExecutor;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.model.FunctionCall;
import harness.model.ToolCall;
import harness.persistence.session.InMemorySessionRepository;
import harness.persistence.task.InMemoryTaskRepository;
import harness.tools.WorkspaceToolRegistryFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Scanner;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConsoleApplicationTest {

    @TempDir
    Path temporaryDirectory;

    private SessionService sessionService;
    private FakeChatClient chatClient;
    private final Map<ModelSettings, FakeChatClient> clientsBySettings = new HashMap<>();
    private ByteArrayOutputStream output;

    @BeforeEach
    void setUp() {
        AppConfig config = AppConfig.fromEnvironment(Map.of(), temporaryDirectory);
        sessionService = new SessionService(new InMemorySessionRepository(), config);
        chatClient = new FakeChatClient();
        clientsBySettings.clear();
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
        chatClient.addResponse(finalResponse("Hello from model"));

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
    void shouldCreateNewSessionWithRequestedModeAndCopySettings() {
        runConsole("/repo " + temporaryDirectory + "\n/new plan\n/exit\n");

        assertEquals(2, sessionService.getSessions().size());
        ChatSession newest = sessionService.getSessions().getFirst();
        assertEquals(RunMode.PLAN, newest.mode());
        assertEquals(temporaryDirectory.toAbsolutePath().normalize(), newest.workspace());
        assertEquals(ModelProvider.POLYSTRATA, newest.modelSettings().provider());
        assertTrue(outputText().contains("Created PLAN session:"));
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
    void shouldUseChatClientResolvedForActiveSessionModelSettings() {
        FakeChatClient ollamaClient = new FakeChatClient();
        ollamaClient.addResponse(finalResponse("Response from Ollama client"));
        clientsBySettings.put(ModelSettings.defaultsFor(ModelProvider.OLLAMA), ollamaClient);

        runConsole("/model ollama\nPing\n/exit\n");

        assertEquals(1, ollamaClient.requestCount);
        assertEquals(0, chatClient.requestCount);
        assertTrue(outputText().contains("Response from Ollama client"));
    }

    @Test
    void shouldSwitchToExistingSession() {
        ChatSession original = sessionService.createSession(RunMode.CHAT);
        ChatSession target = sessionService.createSession(RunMode.CHAT);
        UUID targetId = original.id();
        assertNotEquals(target.id(), targetId);

        runConsole("/use " + targetId + "\n/exit\n");

        assertTrue(outputText().contains("Active session: " + targetId));
    }

    @Test
    void shouldChangeCurrentSessionMode() {
        runConsole("/mode plan\n/exit\n");

        assertEquals(RunMode.PLAN, sessionService.getSessions().getFirst().mode());
        assertTrue(outputText().contains("Session mode changed to: PLAN"));
    }

    @Test
    void shouldRejectUnsupportedMode() {
        runConsole("/mode administrator\n/exit\n");

        assertEquals(RunMode.CHAT, sessionService.getSessions().getFirst().mode());
        assertTrue(outputText().contains("Unsupported run mode"));
    }

    @Test
    void shouldRoutePlanSessionMessageThroughWorkspaceResearchAndPlanner() {
        addResearchAndPlanResponses(chatClient);
        sessionService.createSession(RunMode.PLAN, temporaryDirectory,
                ModelSettings.defaultsFor(ModelProvider.OLLAMA));

        runConsole("Create a small feature plan\n/exit\n");

        ChatSession session = sessionService.getSessions().getFirst();
        assertEquals(2, session.messages().size());
        assertTrue(session.messages().get(1).content().contains("Observed project structure"));
        assertTrue(outputText().contains("PLAN result:"));
        assertEquals(3, chatClient.requestCount);
    }

    @Test
    void shouldExecuteAgentOnlyAfterResearchPlanAndApproval() {
        addResearchAndPlanResponses(chatClient);
        chatClient.addResponse(finalResponse("Agent finished the task"));
        sessionService.createSession(RunMode.AGENT, temporaryDirectory,
                ModelSettings.defaultsFor(ModelProvider.OLLAMA));

        runConsole("Implement a small change\nAPPROVE\n/exit\n");

        ChatSession session = sessionService.getSessions().getFirst();
        assertEquals(2, session.messages().size());
        assertTrue(session.messages().get(1).content().contains("Agent finished the task"));
        assertTrue(outputText().contains("Type APPROVE"));
        assertEquals(4, chatClient.requestCount);
    }

    @Test
    void shouldNotRunAgentWhenPlanIsRejected() {
        addResearchAndPlanResponses(chatClient);
        sessionService.createSession(RunMode.AGENT, temporaryDirectory,
                ModelSettings.defaultsFor(ModelProvider.OLLAMA));

        runConsole("Implement a small change\nNO\n/exit\n");

        ChatSession session = sessionService.getSessions().getFirst();
        assertEquals(2, session.messages().size());
        assertTrue(session.messages().get(1).content().contains("Agent execution was not started"));
        assertEquals(3, chatClient.requestCount);
    }

    @Test
    void shouldContinueAfterListingSessionsAndChangingWorkspaceAndModel() {
        chatClient.addResponse(finalResponse("Console still accepts input"));
        String commands = "/repo \"" + temporaryDirectory + "\"\n"
                + "/sessions\n"
                + "/repo\n"
                + "/model ollama\n"
                + "/model\n"
                + "Ping\n"
                + "/exit\n";

        runConsole(commands);

        ChatSession session = sessionService.getSessions().getFirst();
        assertEquals(temporaryDirectory.toAbsolutePath().normalize(), session.workspace());
        assertEquals(ModelProvider.OLLAMA, session.modelSettings().provider());
        assertTrue(outputText().contains("Sessions:"));
        assertTrue(outputText().contains("* "));
        assertTrue(outputText().contains("Workspace changed to:"));
        assertTrue(outputText().contains("Workspace:"));
        assertTrue(outputText().contains("Model changed: provider=ollama"));
        assertTrue(outputText().contains("Console still accepts input"));
    }

    private void runConsole(String input) {
        Scanner scanner = new Scanner(input);
        PrintStream printStream = new PrintStream(output, true, StandardCharsets.UTF_8);
        ApprovalHandler approvalHandler = new ConsoleApprovalHandler(scanner, printStream);
        ChatClientProvider provider = settings -> clientsBySettings.getOrDefault(settings, chatClient);
        ChatService chatService = new ChatService(sessionService, provider);
        CommandExecutor commandExecutor = (command, directory, timeout) ->
                new CommandExecutor.Result(0, "BUILD SUCCESS", false, false);
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(
                commandExecutor, approvalHandler
        );
        WorkspaceResearchService researchService = new WorkspaceResearchService(provider, registryFactory, 5);
        PlanTaskService planTaskService = new PlanTaskService(provider, researchService);
        AgentTaskServiceFactory agentFactory = new AgentTaskServiceFactory(
                provider, registryFactory, 5
        );
        TaskManager taskManager = new TaskManager(
                planTaskService, agentFactory, approvalHandler, new InMemoryTaskRepository()
        );
        ApplicationMessageService messageService = new ApplicationMessageService(
                sessionService, chatService, taskManager
        );
        ConsoleApplication application = new ConsoleApplication(
                scanner, printStream, sessionService, messageService
        );
        application.run();
    }

    private static void addResearchAndPlanResponses(FakeChatClient client) {
        client.addResearchToolCall();
        client.addResponse(finalResponse("Observed project structure: Maven source and test directories are present."));
        client.addPlanResponse();
    }

    private String outputText() {
        return output.toString(StandardCharsets.UTF_8);
    }

    private static ChatResponse finalResponse(String content) {
        return new ChatResponse("test-model", ChatMessage.assistant(content), true);
    }

    private static final class FakeChatClient implements ChatClient {

        private final Queue<ChatResponse> responses = new ArrayDeque<>();
        private int requestCount;

        void addResponse(ChatResponse response) {
            responses.add(response);
        }

        void addResearchToolCall() {
            ToolCall call = new ToolCall("research-call", new FunctionCall(0, "list_directory", Map.of("path", ".")));
            responses.add(new ChatResponse("test-model",
                    new ChatMessage("assistant", null, null, null, null, List.of(call)), true));
        }

        void addPlanResponse() {
            ToolCall call = new ToolCall("plan-call", new FunctionCall(0, "submit_plan", Map.of(
                    "steps", List.of(Map.of("id", 1, "description", "Inspect the project structure"))
            )));
            responses.add(new ChatResponse("test-model",
                    new ChatMessage("assistant", null, null, null, null, List.of(call)), true));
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
