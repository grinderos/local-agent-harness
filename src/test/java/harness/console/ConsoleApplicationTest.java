package harness.console;

import harness.api.ChatClient;
import harness.api.ChatClientProvider;
import harness.application.approval.ApprovalHandler;
import harness.application.chat.ChatService;
import harness.application.message.ApplicationMessageService;
import harness.application.session.ChatSession;
import harness.application.session.SessionDeletionService;
import harness.application.session.SessionService;
import harness.application.task.AgentTaskServiceFactory;
import harness.application.task.PlanTaskService;
import harness.application.task.TaskManager;
import harness.application.task.TaskSnapshot;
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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConsoleApplicationTest {

    @TempDir
    Path temporaryDirectory;

    private InMemorySessionRepository sessionRepository;
    private InMemoryTaskRepository taskRepository;
    private SessionService sessionService;
    private FakeChatClient chatClient;
    private final Map<ModelSettings, FakeChatClient> clientsBySettings = new HashMap<>();
    private ByteArrayOutputStream output;

    @BeforeEach
    void setUp() {
        AppConfig config = AppConfig.fromEnvironment(Map.of(), temporaryDirectory);
        sessionRepository = new InMemorySessionRepository();
        taskRepository = new InMemoryTaskRepository();
        sessionService = new SessionService(sessionRepository, config);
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
    void shouldNotSendPlainTextWithoutSendCommand() {
        chatClient.addResponse(finalResponse("This response must not be requested"));

        runConsole("Hello\n/exit\n");

        ChatSession session = sessionService.getSessions().getFirst();
        assertTrue(session.messages().isEmpty());
        assertEquals(0, chatClient.requestCount);
        assertTrue(outputText().contains(
                "[INFO] To send a message, use /send, enter the text, then finish with /end."));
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

        runConsole("/model ollama\n/send\nPing\n/end\n/exit\n");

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

        runConsole("/send\nCreate a small feature plan\n/end\n/exit\n");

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

        runConsole("/send\nImplement a small change\n/end\nAPPROVE\n/exit\n");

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

        runConsole("/send\nImplement a small change\n/end\nNO\n/exit\n");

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
                + "/send\nPing\n/end\n"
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

    @Test
    void shouldDeleteAllOtherSessionsAndKeepActiveSessionAndTaskHistory() {
        ChatSession oldSession = sessionService.createSession(RunMode.AGENT);
        ChatSession activeSession = sessionService.createSession(RunMode.AGENT);
        sessionService.markActive(activeSession.id());
        TaskSnapshot oldTask = TaskSnapshot.create(oldSession.id(), RunMode.AGENT, "Old task");
        TaskSnapshot activeTask = TaskSnapshot.create(activeSession.id(), RunMode.AGENT, "Keep this task");
        UUID missingSessionId = UUID.randomUUID();
        TaskSnapshot orphanTask = TaskSnapshot.create(missingSessionId, RunMode.AGENT, "Orphan task");
        taskRepository.save(oldTask);
        taskRepository.save(activeTask);
        taskRepository.save(orphanTask);

        runConsole("/delete all\nDELETE ALL\n/exit\n");

        assertEquals(1, sessionService.getSessions().size());
        assertEquals(activeSession.id(), sessionService.getSessions().getFirst().id());
        assertEquals(1, taskRepository.findBySessionId(activeSession.id()).size());
        assertTrue(taskRepository.findById(oldTask.id()).isEmpty());
        assertTrue(taskRepository.findById(orphanTask.id()).isEmpty());
        assertTrue(outputText().contains("Active session kept: " + activeSession.id()));
        assertTrue(outputText().contains("(1 orphaned)."));
    }

    @Test
    void shouldCancelDeleteAllWhenConfirmationDoesNotMatch() {
        ChatSession oldSession = sessionService.createSession(RunMode.PLAN);
        ChatSession activeSession = sessionService.createSession(RunMode.CHAT);
        sessionService.markActive(activeSession.id());
        TaskSnapshot oldTask = TaskSnapshot.create(oldSession.id(), RunMode.PLAN, "Old task");
        taskRepository.save(oldTask);

        runConsole("/delete all\nDELETE\n/exit\n");

        assertEquals(2, sessionService.getSessions().size());
        assertTrue(sessionService.getSessions().stream().anyMatch(session -> session.id().equals(oldSession.id())));
        assertTrue(sessionService.getSessions().stream().anyMatch(session -> session.id().equals(activeSession.id())));
        assertEquals(oldTask, taskRepository.findById(oldTask.id()).orElseThrow());
        assertTrue(outputText().contains("Bulk session deletion cancelled."));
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
                planTaskService, agentFactory, approvalHandler, taskRepository
        );
        ApplicationMessageService messageService = new ApplicationMessageService(
                sessionService, chatService, taskManager
        );
        SessionDeletionService deletionService = new SessionDeletionService(
                sessionRepository, taskRepository, taskManager::isTaskRunning
        );
        ConsoleApplication application = new ConsoleApplication(
                ConsoleInput.shared(scanner), printStream, sessionService, messageService, deletionService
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
