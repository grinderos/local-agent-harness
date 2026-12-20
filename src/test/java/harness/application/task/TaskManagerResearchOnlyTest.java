package harness.application.task;

import harness.agent.budget.TaskBudgetSettings;
import harness.application.approval.ApprovalHandler;
import harness.application.approval.ApprovalRequest;
import harness.application.event.ApplicationEvent;
import harness.application.event.TaskStateChangedEvent;
import harness.application.session.ChatSession;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.execution.CommandExecutor;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.model.FunctionCall;
import harness.model.ToolCall;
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

class TaskManagerResearchOnlyTest {

    private static final String MODEL = "research-only-task-test";
    private static final String SOURCE_PATH = "src/main/java/demo/Summarizer.java";
    private static final String SOURCE_CONTENT = "package demo;\nclass Summarizer { int add(int a, int b) { return a + b; } }";

    @TempDir
    Path workspace;

    @Test
    void shouldCompleteInformationalAgentTaskWithoutPlanApprovalOrExecution() throws IOException {
        Path sourceFile = workspace.resolve(SOURCE_PATH);
        Files.createDirectories(sourceFile.getParent());
        Files.writeString(sourceFile, SOURCE_CONTENT);

        FakeChatClient client = new FakeChatClient(
                toolCallResponse("read-1", "read_file", Map.of("path", SOURCE_PATH)),
                toolCallResponse("read-2", "read_file", Map.of("path", SOURCE_PATH)),
                finalResponse("Содержимое Summarizer.java после двух чтений совпало. "
                        + "Оба раза получен один и тот же исходный текст."),
                planResponseWithoutExecution()
        );
        List<ApprovalRequest> approvals = new ArrayList<>();
        ApprovalHandler approvalHandler = request -> {
            approvals.add(request);
            return true;
        };
        CommandExecutor unusedExecutor = (command, directory, timeout) -> {
            throw new AssertionError("No command should be executed for a research-only task");
        };
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(
                unusedExecutor, approvalHandler);
        var provider = (harness.api.ChatClientProvider) settings -> client;
        WorkspaceResearchService researchService = new WorkspaceResearchService(provider, registryFactory, 5);
        PlanTaskService planTaskService = new PlanTaskService(provider, researchService);
        AgentTaskServiceFactory executionFactory = new AgentTaskServiceFactory(provider, registryFactory, 5);
        InMemoryTaskRepository repository = new InMemoryTaskRepository();
        List<ApplicationEvent> events = new ArrayList<>();
        TaskManager taskManager = new TaskManager(
                planTaskService, executionFactory, approvalHandler, repository, events::add,
                TaskBudgetSettings.defaults());
        ChatSession session = ChatSession.create(
                RunMode.AGENT, workspace, ModelSettings.defaultsFor(ModelProvider.OLLAMA));

        TaskSnapshot result = taskManager.executeAgentTask(session,
                "Прочитай файл " + SOURCE_PATH + ". Затем отдельным вызовом read_file повторно прочитай этот же файл. "
                        + "Не изменяй файлы. После второго чтения сообщи, совпало ли содержимое.");

        assertEquals(TaskState.COMPLETED, result.state());
        assertFalse(result.plan().requiresExecution());
        assertTrue(result.plan().steps().isEmpty());
        assertTrue(result.plan().allowedFileChanges().isEmpty());
        assertNull(result.planApproved(), "No plan approval should be requested for a research-only task");
        assertTrue(result.response().toLowerCase(Locale.ROOT).contains("содержимое summarizer.java"));
        assertEquals(List.of("read_file"), result.researchToolNames());
        assertTrue(approvals.isEmpty(), "No EXECUTE_PLAN approval is needed");
        assertEquals(4, client.requests.size(), "Research plus one planner decision; no execution Agent request");
        assertEquals(List.of(
                TaskState.NEW, TaskState.RESEARCHING, TaskState.PLANNING, TaskState.COMPLETED
        ), states(events));
        assertEquals(1, repository.findBySessionId(session.id()).size());
        assertEquals(2, result.executionReport().toolExecutions().stream()
                .filter(tool -> tool.phase() == TaskExecutionReport.Phase.WORKSPACE_RESEARCH
                        && "read_file".equals(tool.toolName()))
                .count());
        assertEquals(SOURCE_CONTENT, Files.readString(sourceFile), "The workspace file must remain unchanged");
    }

    private static List<TaskState> states(List<ApplicationEvent> events) {
        return events.stream()
                .filter(TaskStateChangedEvent.class::isInstance)
                .map(TaskStateChangedEvent.class::cast)
                .map(TaskStateChangedEvent::newState)
                .toList();
    }

    private static ChatResponse toolCallResponse(String id, String name, Map<String, Object> arguments) {
        ToolCall call = new ToolCall(id, new FunctionCall(0, name, arguments));
        return new ChatResponse(MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(call)), true);
    }

    private static ChatResponse planResponseWithoutExecution() {
        ToolCall call = new ToolCall("plan-noop", new FunctionCall(0, "submit_plan", Map.of(
                "steps", List.of(), "files_to_change", List.of())));
        return new ChatResponse(MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(call)), true);
    }

    private static ChatResponse finalResponse(String content) {
        return new ChatResponse(MODEL, ChatMessage.assistant(content), true);
    }

    private static final class FakeChatClient implements harness.api.ChatClient {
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
                throw new IOException("No scripted response remains; an unexpected Agent phase was started");
            }
            return response;
        }
    }
}
