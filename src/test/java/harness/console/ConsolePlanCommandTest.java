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
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Scanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConsolePlanCommandTest {

    @TempDir
    Path workspace;

    private SessionService sessionService;
    private FakeChatClient client;
    private ByteArrayOutputStream output;

    @BeforeEach
    void setUp() {
        AppConfig config = AppConfig.fromEnvironment(Map.of(), workspace);
        sessionService = new SessionService(new InMemorySessionRepository(), config);
        client = new FakeChatClient();
        output = new ByteArrayOutputStream();
    }

    @Test
    void shouldApplyPlanNewToTheNextSendAndStoreItsDraft() {
        client.addResearchAndPlanResponses();
        ChatSession planSession = sessionService.createSession(
                RunMode.PLAN, workspace, ModelSettings.defaultsFor(ModelProvider.OLLAMA));

        runConsole("/plan new\n/send\nCreate a plan for the new reporting endpoint\n/end\n/exit\n");

        ChatSession updated = sessionService.getSession(planSession.id());
        assertEquals("Create a plan for the new reporting endpoint", updated.planState().originalRequest());
        assertEquals("DRAFT", updated.planState().status().name());
        assertTrue(outputText().contains("Plan command queued for the next /send message: new"));
        assertTrue(outputText().contains("revision 1"));
        assertEquals(3, client.requestCount);
    }

    @Test
    void shouldClearQueuedPlanCommandWhenTheUserChangesMode() {
        client.addResponse(new ChatResponse("test-model", ChatMessage.assistant("CHAT response"), true));
        ChatSession session = sessionService.createSession(
                RunMode.PLAN, workspace, ModelSettings.defaultsFor(ModelProvider.OLLAMA));

        runConsole("/plan new\n/mode chat\n/send\nJust a chat message\n/end\n/exit\n");

        ChatSession updated = sessionService.getSession(session.id());
        assertNull(updated.planState());
        assertEquals(1, client.requestCount, "The queued PLAN command must not leak into CHAT mode");
        assertTrue(outputText().contains("CHAT response"));
    }

    private void runConsole(String input) {
        Scanner scanner = new Scanner(input);
        PrintStream printStream = new PrintStream(output, true, StandardCharsets.UTF_8);
        ApprovalHandler approvalHandler = new ConsoleApprovalHandler(scanner, printStream);
        ChatClientProvider provider = settings -> client;
        ChatService chatService = new ChatService(sessionService, provider);
        CommandExecutor commandExecutor = (command, directory, timeout) ->
                new CommandExecutor.Result(0, "BUILD SUCCESS", false, false);
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(
                commandExecutor, approvalHandler);
        WorkspaceResearchService researchService = new WorkspaceResearchService(provider, registryFactory, 5);
        PlanTaskService planTaskService = new PlanTaskService(provider, researchService);
        AgentTaskServiceFactory agentFactory = new AgentTaskServiceFactory(provider, registryFactory, 5);
        TaskManager taskManager = new TaskManager(
                planTaskService, agentFactory, approvalHandler, new InMemoryTaskRepository());
        ApplicationMessageService messageService = new ApplicationMessageService(
                sessionService, chatService, taskManager);
        new ConsoleApplication(scanner, printStream, sessionService, messageService).run();
    }

    private String outputText() {
        return output.toString(StandardCharsets.UTF_8);
    }

    private static final class FakeChatClient implements ChatClient {
        private final Queue<ChatResponse> responses = new ArrayDeque<>();
        private int requestCount;

        void addResponse(ChatResponse response) {
            responses.add(response);
        }

        void addResearchAndPlanResponses() {
            var researchCall = new harness.model.ToolCall("research-call",
                    new harness.model.FunctionCall(0, "list_directory", Map.of("path", ".")));
            responses.add(new ChatResponse("test-model",
                    new ChatMessage("assistant", null, null, null, null, List.of(researchCall)), true));
            responses.add(new ChatResponse("test-model",
                    ChatMessage.assistant("Observed project structure and source conventions."), true));
            var planCall = new harness.model.ToolCall("plan-call",
                    new harness.model.FunctionCall(0, "submit_plan", Map.of(
                            "steps", List.of(Map.of("id", 1, "description", "Plan the reporting endpoint")),
                            "files_to_change", List.of("src/main/java/demo/ReportController.java")
                    )));
            responses.add(new ChatResponse("test-model",
                    new ChatMessage("assistant", null, null, null, null, List.of(planCall)), true));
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
                throw new IOException("No fake model response configured");
            }
            return response;
        }
    }
}
