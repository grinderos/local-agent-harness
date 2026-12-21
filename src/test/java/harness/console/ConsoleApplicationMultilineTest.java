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
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Scanner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConsoleApplicationMultilineTest {

    private static final String MODEL = "test-model";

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
    void shouldSendMultilineChatInputAsOneMessageAndOneModelRequest() {
        client.addResponse(finalResponse("Single response"));

        runConsole("/send\nFirst line\nSecond line\n\nFourth line\n/end\n/exit\n");

        ChatSession session = sessionService.getSessions().getFirst();
        assertEquals(2, session.messages().size());
        assertEquals("First line\nSecond line\n\nFourth line", session.messages().getFirst().content());
        assertEquals(1, client.requestCount);
        assertEquals(1, occurrences(outputText(), "Assistant:"));
        assertTrue(outputText().contains("Single response"));
        assertEquals(1, occurrences(outputText(), "Enter message text. Finish with a line containing /end."));
        assertFalse(outputText().contains("[INFO] Enter next line text or finish with '/end'>"),
                "Multiline input must not print a continuation prompt for each line");
        assertFalse(outputText().contains("...>"), "Multiline mode must not print repeated continuation markers");
    }

    @Test
    void shouldRunExactlyOnePlanForMultilinePrompt() {
        addResearchAndPlanResponses();
        ChatSession planSession = sessionService.createSession(
                RunMode.PLAN, workspace, ModelSettings.defaultsFor(ModelProvider.OLLAMA));

        runConsole("/send\nInvestigate the Maven project.\n"
                + "1. Read Calculator.java and CalculatorTest.java.\n"
                + "2. Explain the failing assertion.\n"
                + "Do not modify files or run Maven.\n/end\n/exit\n");

        ChatSession updated = sessionService.getSession(planSession.id());
        assertEquals(2, updated.messages().size());
        assertEquals("Investigate the Maven project.\n"
                + "1. Read Calculator.java and CalculatorTest.java.\n"
                + "2. Explain the failing assertion.\n"
                + "Do not modify files or run Maven.", updated.messages().getFirst().content());
        assertEquals(3, client.requestCount, "One research loop and one planning response should run once");
        assertEquals(1, occurrences(outputText(), "PLAN result:"));
    }

    @Test
    void shouldKeepApprovalInputSeparateFromMultilineAgentPrompt() {
        addResearchAndPlanResponses();
        client.addResponse(finalResponse("Agent finished the task"));
        ChatSession agentSession = sessionService.createSession(
                RunMode.AGENT, workspace, ModelSettings.defaultsFor(ModelProvider.OLLAMA));

        runConsole("/send\nImplement the requested change.\n"
                + "1. Inspect the relevant source and test.\n"
                + "2. Change only the implementation.\n/end\nAPPROVE\n/exit\n");

        ChatSession updated = sessionService.getSession(agentSession.id());
        assertEquals(2, updated.messages().size());
        assertEquals("Implement the requested change.\n"
                + "1. Inspect the relevant source and test.\n"
                + "2. Change only the implementation.", updated.messages().getFirst().content());
        assertEquals(4, client.requestCount,
                "Research, research summary, plan and implementation should run exactly once");
        assertTrue(updated.messages().getLast().content().contains("Agent finished the task"));
        assertTrue(outputText().contains("APPROVAL REQUIRED: EXECUTE_PLAN"));
    }

    @Test
    void shouldDiscardMultilineMessageWhenEndDelimiterIsMissing() {
        runConsole("/send\nFirst line\nSecond line\n");

        ChatSession session = sessionService.getSessions().getFirst();
        assertTrue(session.messages().isEmpty());
        assertEquals(0, client.requestCount);
        assertTrue(outputText().contains("Multi-line message discarded: /end was not received."));
        assertFalse(outputText().contains("Assistant:"));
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
                commandExecutor, approvalHandler
        );
        WorkspaceResearchService researchService = new WorkspaceResearchService(provider, registryFactory, 5);
        PlanTaskService planTaskService = new PlanTaskService(provider, researchService);
        AgentTaskServiceFactory agentFactory = new AgentTaskServiceFactory(provider, registryFactory, 5);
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

    private void addResearchAndPlanResponses() {
        ToolCall call = new ToolCall("research-call", new FunctionCall(0, "list_directory", Map.of("path", ".")));
        client.addResponse(new ChatResponse(MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(call)), true));
        client.addResponse(finalResponse("Observed project structure: Maven source and test directories are present."));
        ToolCall plan = new ToolCall("plan-call", new FunctionCall(0, "submit_plan", Map.of(
                "steps", List.of(Map.of("id", 1, "description", "Inspect and implement the requested change"))
        )));
        client.addResponse(new ChatResponse(MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(plan)), true));
    }

    private ChatResponse finalResponse(String content) {
        return new ChatResponse(MODEL, ChatMessage.assistant(content), true);
    }

    private String outputText() {
        return output.toString(StandardCharsets.UTF_8);
    }

    private int occurrences(String text, String value) {
        int count = 0;
        int from = 0;
        while ((from = text.indexOf(value, from)) >= 0) {
            count++;
            from += value.length();
        }
        return count;
    }

    private static final class FakeChatClient implements ChatClient {

        private final Queue<ChatResponse> responses = new ArrayDeque<>();
        private int requestCount;

        private void addResponse(ChatResponse response) {
            responses.add(response);
        }

        @Override
        public String model() {
            return MODEL;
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
