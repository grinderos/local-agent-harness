package harness.application.message;

import harness.api.ChatClient;
import harness.api.ChatClientProvider;
import harness.application.approval.ApprovalHandler;
import harness.application.chat.ChatService;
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
import harness.execution.CommandExecutor;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.model.FunctionCall;
import harness.model.ToolCall;
import harness.persistence.session.InMemorySessionRepository;
import harness.persistence.task.InMemoryTaskRepository;
import harness.tools.WorkspaceToolRegistryFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApplicationMessageServiceResearchOnlyTest {

    private static final String MODEL = "application-research-only-test";
    private static final String SOURCE_PATH = "src/main/java/demo/Summarizer.java";
    private static final String SOURCE_CONTENT = "package demo; class Summarizer { int add(int a, int b) { return a + b; } }";

    @TempDir
    Path workspace;

    @Test
    void shouldReturnDirectAgentAnswerWithoutCreatingOrApprovingAnEmptyPlan() throws IOException {
        Path source = workspace.resolve(SOURCE_PATH);
        Files.createDirectories(source.getParent());
        Files.writeString(source, SOURCE_CONTENT);
        FakeChatClient client = new FakeChatClient(
                toolResponse("read-1"),
                toolResponse("read-2"),
                finalResponse("Содержимое Summarizer.java после двух чтений совпало."),
                researchOnlyPlanResponse());
        List<Object> approvals = new ArrayList<>();
        ApplicationMessageService service = createService(client, RunMode.AGENT, approvals);
        ChatSession session = serviceSession;

        SessionMessageResult result = service.sendMessage(session.id(),
                "Прочитай файл " + SOURCE_PATH + ". Затем отдельным вызовом read_file повторно прочитай этот же файл. "
                        + "Не изменяй файлы. После второго чтения сообщи, совпало ли содержимое.");

        ChatSession updated = sessionService.getSession(session.id());
        assertEquals(SessionMessageResult.Status.COMPLETED, result.status());
        assertTrue(result.content().toLowerCase(Locale.ROOT).contains("содержимое summarizer.java"));
        assertFalse(result.content().contains("Approved session plan:"));
        assertEquals(2, updated.messages().size());
        assertNull(updated.planState(), "Research-only tasks must not create a session plan draft");
        assertTrue(approvals.isEmpty(), "No plan approval or other approval is expected");
        assertEquals(4, client.requests.size(), "Research and Planner only; Execution must not start");
        assertEquals(SOURCE_CONTENT, Files.readString(source));
    }

    @Test
    void shouldReturnDirectPlanModeAnswerWithoutSavingAnEmptyDraft() throws IOException {
        Path source = workspace.resolve(SOURCE_PATH);
        Files.createDirectories(source.getParent());
        Files.writeString(source, SOURCE_CONTENT);
        FakeChatClient client = new FakeChatClient(
                toolResponse("directory"),
                finalResponse("The workspace is a Maven project with src/main and src/test."),
                researchOnlyPlanResponse());
        List<Object> approvals = new ArrayList<>();
        ApplicationMessageService service = createService(client, RunMode.PLAN, approvals);
        ChatSession session = serviceSession;

        SessionMessageResult result = service.sendMessage(session.id(), "Describe the project structure.");

        ChatSession updated = sessionService.getSession(session.id());
        assertEquals(SessionMessageResult.Status.COMPLETED, result.status());
        assertTrue(result.content().contains("Maven project"));
        assertFalse(result.content().contains("Plan (draft"));
        assertFalse(result.content().contains("Switch to AGENT mode"));
        assertNull(updated.planState(), "An empty plan must not be persisted as a draft");
        assertEquals(2, updated.messages().size());
        assertTrue(approvals.isEmpty());
        assertEquals(3, client.requests.size());
    }

    private SessionService sessionService;
    private ChatSession serviceSession;

    private ApplicationMessageService createService(
            FakeChatClient client,
            RunMode mode,
            List<Object> approvals
    ) {
        sessionService = new SessionService(new InMemorySessionRepository(), AppConfig.fromEnvironment(Map.of(), workspace));
        serviceSession = sessionService.createSession(mode, workspace,
                ModelSettings.defaultsFor(ModelProvider.OLLAMA));
        ChatClientProvider provider = settings -> client;
        ApprovalHandler approvalHandler = request -> {
            approvals.add(request);
            return true;
        };
        CommandExecutor unusedExecutor = (command, directory, timeout) -> {
            throw new AssertionError("A research-only task must not execute a command");
        };
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(
                unusedExecutor, approvalHandler);
        WorkspaceResearchService researchService = new WorkspaceResearchService(provider, registryFactory, 5);
        PlanTaskService planTaskService = new PlanTaskService(provider, researchService);
        AgentTaskServiceFactory executionFactory = new AgentTaskServiceFactory(provider, registryFactory, 5);
        TaskManager taskManager = new TaskManager(
                planTaskService, executionFactory, approvalHandler, new InMemoryTaskRepository());
        return new ApplicationMessageService(sessionService, new ChatService(sessionService, provider), taskManager);
    }

    private static ChatResponse toolResponse(String id) {
        ToolCall call = new ToolCall(id, new FunctionCall(0, "read_file", Map.of("path", SOURCE_PATH)));
        return new ChatResponse(MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(call)), true);
    }

    private static ChatResponse researchOnlyPlanResponse() {
        ToolCall call = new ToolCall("research-only-plan", new FunctionCall(0, "submit_plan", Map.of(
                "steps", List.of(), "files_to_change", List.of())));
        return new ChatResponse(MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(call)), true);
    }

    private static ChatResponse finalResponse(String content) {
        return new ChatResponse(MODEL, ChatMessage.assistant(content), true);
    }

    private static final class FakeChatClient implements ChatClient {
        private final Queue<ChatResponse> responses = new ArrayDeque<>();
        private final List<ChatRequest> requests = new ArrayList<>();

        private FakeChatClient(ChatResponse... responses) {
            this.responses.addAll(List.of(responses));
        }

        @Override
        public String model() {
            return MODEL;
        }

        @Override
        public ChatResponse chat(ChatRequest request) throws IOException {
            requests.add(request);
            ChatResponse response = responses.poll();
            if (response == null) {
                throw new IOException("No scripted response remains; an unexpected Agent phase started");
            }
            return response;
        }
    }
}
