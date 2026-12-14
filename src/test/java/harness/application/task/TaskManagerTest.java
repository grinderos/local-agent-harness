package harness.application.task;

import harness.api.ChatClient;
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
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskManagerTest {

    private static final String MODEL = "task-manager-test-model";
    private static final String TASK = "Add a health endpoint";
    private static final ModelSettings SETTINGS = ModelSettings.defaultsFor(ModelProvider.OLLAMA);

    @TempDir
    Path workspace;

    @Test
    void shouldTrackReadOnlyPlanWorkflowAndPublishStateEvents() throws IOException {
        FakeChatClient client = clientWithResearchAndPlan();
        InMemoryTaskRepository repository = new InMemoryTaskRepository();
        List<ApplicationEvent> events = new ArrayList<>();
        List<ApprovalRequest> approvals = new ArrayList<>();
        TaskManager manager = createManager(client, repository, approvals, request -> true, events);
        ChatSession session = createSession(RunMode.PLAN);

        TaskSnapshot result = manager.createPlan(session, TASK);

        assertEquals(TaskState.COMPLETED, result.state());
        assertEquals(RunMode.PLAN, result.mode());
        assertTrue(result.researchSummary().contains("Maven project"));
        assertEquals(List.of("list_directory"), result.researchToolNames());
        assertEquals("Inspect the existing source conventions", result.plan().steps().getFirst().description());
        assertNull(result.planApproved());
        assertTrue(approvals.isEmpty());
        assertEquals(3, client.requests.size());
        assertEquals(List.of(TaskState.NEW, TaskState.RESEARCHING, TaskState.PLANNING, TaskState.COMPLETED),
                states(events));
        assertEquals(1, repository.findBySessionId(session.id()).size());
        assertEquals(List.of(result), manager.getTasksForSession(session.id()));
        assertTrue(manager.getTasksForSession(java.util.UUID.randomUUID()).isEmpty());
    }

    @Test
    void shouldRequirePlanApprovalBeforeAgentExecutionAndTrackAllStates() throws IOException {
        FakeChatClient client = clientWithResearchAndPlan();
        client.addResponse(finalResponse("Agent implemented the endpoint"));
        InMemoryTaskRepository repository = new InMemoryTaskRepository();
        List<ApplicationEvent> events = new ArrayList<>();
        List<ApprovalRequest> approvals = new ArrayList<>();
        TaskManager manager = createManager(client, repository, approvals, request -> true, events);
        ChatSession session = createSession(RunMode.AGENT);

        TaskSnapshot result = manager.executeAgentTask(session, TASK);

        assertEquals(TaskState.COMPLETED, result.state());
        assertEquals(Boolean.TRUE, result.planApproved());
        assertEquals("Agent implemented the endpoint", result.response());
        assertEquals(1, approvals.size());
        assertEquals("EXECUTE_PLAN", approvals.getFirst().type().name());
        assertEquals(4, client.requests.size());
        assertTrue(client.requests.get(3).messages().getFirst().content().contains("Maven project"));
        List<String> executionTools = client.requests.get(3).tools().stream()
                .map(tool -> tool.function().name()).toList();
        assertTrue(executionTools.contains("write_file"));
        assertTrue(executionTools.contains("maven"));
        assertEquals(List.of(
                TaskState.NEW,
                TaskState.RESEARCHING,
                TaskState.PLANNING,
                TaskState.WAITING_APPROVAL,
                TaskState.RUNNING,
                TaskState.COMPLETED
        ), states(events));
    }

    @Test
    void shouldStopAtPlanRejectedWithoutStartingExecution() throws IOException {
        FakeChatClient client = clientWithResearchAndPlan();
        InMemoryTaskRepository repository = new InMemoryTaskRepository();
        List<ApplicationEvent> events = new ArrayList<>();
        List<ApprovalRequest> approvals = new ArrayList<>();
        TaskManager manager = createManager(client, repository, approvals, request -> false, events);
        ChatSession session = createSession(RunMode.AGENT);

        TaskSnapshot result = manager.executeAgentTask(session, TASK);

        assertEquals(TaskState.PLAN_REJECTED, result.state());
        assertEquals(Boolean.FALSE, result.planApproved());
        assertEquals(3, client.requests.size(), "Only research and planning requests should reach the model");
        assertEquals(1, approvals.size());
        assertEquals(List.of(
                TaskState.NEW,
                TaskState.RESEARCHING,
                TaskState.PLANNING,
                TaskState.WAITING_APPROVAL,
                TaskState.PLAN_REJECTED
        ), states(events));
    }

    @Test
    void shouldMarkTaskFailedWhenResearchDidNotUseWorkspaceTools() {
        FakeChatClient client = new FakeChatClient(finalResponse("An unsupported guess about the project"));
        InMemoryTaskRepository repository = new InMemoryTaskRepository();
        List<ApprovalRequest> approvals = new ArrayList<>();
        TaskManager manager = createManager(client, repository, approvals, request -> true, new ArrayList<>());
        ChatSession session = createSession(RunMode.PLAN);

        assertThrows(IOException.class, () -> manager.createPlan(session, TASK));

        TaskSnapshot stored = repository.findBySessionId(session.id()).getFirst();
        assertEquals(TaskState.FAILED, stored.state());
        assertNotNull(stored.failure());
        assertFalse(stored.failure().isBlank());
        assertTrue(approvals.isEmpty());
    }

    private TaskManager createManager(
            FakeChatClient client,
            InMemoryTaskRepository repository,
            List<ApprovalRequest> approvals,
            ApprovalHandler decisionHandler,
            List<ApplicationEvent> events
    ) {
        var provider = (harness.api.ChatClientProvider) settings -> client;
        ApprovalHandler recordingApprovalHandler = request -> {
            if (request.type() == harness.application.approval.ApprovalType.EXECUTE_PLAN) {
                approvals.add(request);
            }
            return decisionHandler.requestApproval(request);
        };
        CommandExecutor commandExecutor = (command, directory, timeout) ->
                new CommandExecutor.Result(0, "BUILD SUCCESS", false, false);
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(
                commandExecutor, recordingApprovalHandler
        );
        WorkspaceResearchService researchService = new WorkspaceResearchService(provider, registryFactory, 5);
        PlanTaskService planTaskService = new PlanTaskService(provider, researchService);
        AgentTaskServiceFactory agentFactory = new AgentTaskServiceFactory(
                provider, registryFactory, 5
        );
        return new TaskManager(
                planTaskService, agentFactory, recordingApprovalHandler, repository, events::add
        );
    }

    private ChatSession createSession(RunMode mode) {
        return ChatSession.create(mode, workspace, SETTINGS);
    }

    private static FakeChatClient clientWithResearchAndPlan() {
        FakeChatClient client = new FakeChatClient(
                toolCallResponse("list_directory", Map.of("path", ".")),
                finalResponse("The workspace is a Maven project with src/main and src/test."),
                planResponse()
        );
        return client;
    }

    private static List<TaskState> states(List<ApplicationEvent> events) {
        return events.stream()
                .filter(TaskStateChangedEvent.class::isInstance)
                .map(TaskStateChangedEvent.class::cast)
                .map(TaskStateChangedEvent::newState)
                .toList();
    }

    private static ChatResponse toolCallResponse(String name, Map<String, Object> arguments) {
        ToolCall call = new ToolCall("research-call", new FunctionCall(0, name, arguments));
        return new ChatResponse(MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(call)), true);
    }

    private static ChatResponse planResponse() {
        ToolCall call = new ToolCall("plan-call", new FunctionCall(0, "submit_plan", Map.of(
                "steps", List.of(Map.of("id", 1, "description", "Inspect the existing source conventions"))
        )));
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

        private void addResponse(ChatResponse response) {
            responses.add(response);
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
                throw new IOException("No fake model response configured");
            }
            return response;
        }
    }
}
