package harness.application.message;

import harness.api.ChatClient;
import harness.api.ChatClientProvider;
import harness.application.approval.ApprovalHandler;
import harness.application.approval.ApprovalRequest;
import harness.application.chat.ChatService;
import harness.application.session.ChatSession;
import harness.application.session.PlanCommand;
import harness.application.session.SessionPlanState;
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
import org.junit.jupiter.api.BeforeEach;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApplicationMessageServiceTest {

    private static final String MODEL = "test-model";
    private static final String TASK = "Add a health endpoint";

    @TempDir
    Path workspace;

    private SessionService sessionService;
    private FakeChatClient client;
    private List<ApprovalRequest> approvalRequests;

    @BeforeEach
    void setUp() {
        AppConfig config = AppConfig.fromEnvironment(Map.of(), workspace);
        sessionService = new SessionService(new InMemorySessionRepository(), config);
        client = new FakeChatClient();
        approvalRequests = new ArrayList<>();
    }

    @Test
    void shouldRouteChatMessagesThroughChatServiceAndPersistConversation() throws IOException {
        client.addResponse(finalResponse("Hello"));
        ChatSession session = createSession(RunMode.CHAT);

        SessionMessageResult result = createService(request -> true).sendMessage(session.id(), "Hi");

        ChatSession updated = sessionService.getSession(session.id());
        assertEquals(RunMode.CHAT, result.mode());
        assertEquals(SessionMessageResult.Status.COMPLETED, result.status());
        assertEquals("Hello", result.content());
        assertEquals(2, updated.messages().size());
        assertTrue(client.requests.getFirst().tools().isEmpty());
    }

    @Test
    void shouldResearchWorkspaceAndBuildPlanInPlanModeWithMavenAvailableButNotInvoked() throws IOException {
        addResearchAndPlanResponses();
        ChatSession session = createSession(RunMode.PLAN);

        SessionMessageResult result = createService(request -> true).sendMessage(session.id(), TASK);

        ChatSession updated = sessionService.getSession(session.id());
        assertEquals(RunMode.PLAN, result.mode());
        assertEquals(SessionMessageResult.Status.COMPLETED, result.status());
        assertTrue(result.content().contains("Observed project: Maven"));
        assertTrue(result.content().contains("Use existing controller conventions"));
        assertEquals(2, updated.messages().size());
        assertEquals(SessionPlanState.Status.DRAFT, updated.planState().status());
        assertEquals(TASK, updated.planState().originalRequest());
        assertEquals("user", updated.messages().get(0).role());
        assertEquals("assistant", updated.messages().get(1).role());
        assertTrue(client.requests.getFirst().tools().stream()
                .anyMatch(tool -> tool.function().name().equals("list_directory")));
        List<String> researchTools = client.requests.getFirst().tools().stream()
                .map(tool -> tool.function().name()).toList();
        assertTrue(researchTools.contains("maven"), "Maven must be available during PLAN research");
        assertFalse(researchTools.contains("write_file"));
        assertFalse(researchTools.contains("delete_file"));
        assertEquals(List.of("submit_plan"), client.requests.get(2).tools().stream()
                .map(tool -> tool.function().name()).toList());
        assertTrue(approvalRequests.isEmpty(), "Maven was available but the model did not request it");
    }

    @Test
    void shouldRouteAgentThroughResearchPlanApprovalAndExecution() throws IOException {
        addResearchAndPlanResponses();
        client.addResponse(finalResponse("Implemented health endpoint"));
        ChatSession session = createSession(RunMode.AGENT);

        SessionMessageResult result = createService(request -> true).sendMessage(session.id(), TASK);

        ChatSession updated = sessionService.getSession(session.id());
        assertEquals(RunMode.AGENT, result.mode());
        assertEquals(SessionMessageResult.Status.COMPLETED, result.status());
        assertTrue(result.content().contains("Workspace research"));
        assertTrue(result.content().contains("Approved session plan:"));
        assertTrue(result.content().contains("Implemented health endpoint"));
        assertEquals(2, updated.messages().size());
        assertEquals(SessionPlanState.Status.APPROVED, updated.planState().status());
        assertEquals(1, approvalRequests.size());
        assertEquals("EXECUTE_PLAN", approvalRequests.getFirst().type().name());
        assertEquals(4, client.requests.size());
        List<String> executionTools = client.requests.get(3).tools().stream()
                .map(tool -> tool.function().name()).toList();
        assertTrue(executionTools.contains("write_file"));
    }

    @Test
    void shouldPersistResearchAndPlanButNeverStartAgentWhenApprovalIsRejected() throws IOException {
        addResearchAndPlanResponses();
        ChatSession session = createSession(RunMode.AGENT);

        SessionMessageResult result = createService(request -> false).sendMessage(session.id(), TASK);

        ChatSession updated = sessionService.getSession(session.id());
        assertEquals(SessionMessageResult.Status.PLAN_REJECTED, result.status());
        assertTrue(result.content().contains("Agent execution was not started"));
        assertTrue(result.content().contains("Observed project: Maven"));
        assertEquals(2, updated.messages().size());
        assertEquals(SessionPlanState.Status.DRAFT, updated.planState().status());
        assertEquals(3, client.requests.size(), "Only research and planning requests should reach the model");
        assertEquals(1, approvalRequests.size());
    }

    @Test
    void shouldReusePlanCreatedInPlanModeAndApproveItOnlyWhenAgentStarts() throws IOException {
        addResearchAndPlanResponses();
        ChatSession planSession = createSession(RunMode.PLAN);
        ApplicationMessageService service = createService(request -> true);

        service.sendMessage(planSession.id(), TASK);
        sessionService.changeMode(planSession.id(), RunMode.AGENT);
        client.addResponse(finalResponse("Implemented using the saved plan"));

        SessionMessageResult result = service.sendMessage(planSession.id(), "Implement step one");

        ChatSession updated = sessionService.getSession(planSession.id());
        assertEquals(SessionMessageResult.Status.COMPLETED, result.status());
        assertEquals(SessionPlanState.Status.APPROVED, updated.planState().status());
        assertEquals(1, updated.planState().revision());
        assertEquals(4, client.requests.size(),
                "AGENT must reuse the PLAN draft without another research or planner request");
        assertEquals(1, approvalRequests.size(), "The draft is approved exactly once before first execution");
        String executionContext = client.requests.get(3).messages().getFirst().content();
        assertTrue(executionContext.contains(TASK));
        assertTrue(executionContext.contains("Previously completed session history"));
        assertTrue(executionContext.contains("Implement step one"));
    }

    @Test
    void shouldContinueApprovedPlanWithoutResearchPlannerOrAnotherPlanApproval() throws IOException {
        addResearchAndPlanResponses();
        client.addResponse(finalResponse("First execution completed"));
        ChatSession session = createSession(RunMode.AGENT);
        ApplicationMessageService service = createService(request -> true);

        service.sendMessage(session.id(), "Implement the health endpoint");
        client.addResponse(finalResponse("Follow-up completed using the same plan"));
        SessionMessageResult followUp = service.sendMessage(session.id(), "Now verify the endpoint");

        ChatSession updated = sessionService.getSession(session.id());
        assertEquals(SessionMessageResult.Status.COMPLETED, followUp.status());
        assertEquals(SessionPlanState.Status.APPROVED, updated.planState().status());
        assertEquals(5, client.requests.size(),
                "The follow-up should issue only one Agent model request");
        assertEquals(1, approvalRequests.size(), "An approved session plan is not approved repeatedly");
        String secondAgentContext = client.requests.get(4).messages().getFirst().content();
        assertTrue(secondAgentContext.contains("Implement the health endpoint"));
        assertTrue(secondAgentContext.contains("First execution completed"));
        assertTrue(secondAgentContext.contains("Harness structured task archive"));
        assertTrue(secondAgentContext.contains("Now verify the endpoint"));
    }

    @Test
    void shouldKeepPreviousApprovedPlanWhenAnUpdateProposalIsRejected() throws IOException {
        addResearchAndPlanResponses();
        client.addResponse(finalResponse("Initial implementation completed"));
        ChatSession session = createSession(RunMode.AGENT);
        ApplicationMessageService service = createService(request -> approvalRequests.size() == 1);

        service.sendMessage(session.id(), "Implement the original objective");
        SessionPlanState approvedBeforeUpdate = sessionService.getSession(session.id()).planState();
        assertEquals(SessionPlanState.Status.APPROVED, approvedBeforeUpdate.status());

        client.addResponse(toolCallResponse("list_directory", Map.of("path", ".")));
        client.addResponse(finalResponse("Updated research for the revised plan"));
        client.addResponse(planResponse("Revised implementation approach"));
        service.queuePlanCommand(session.id(), PlanCommand.UPDATE);

        SessionMessageResult result = service.sendMessage(session.id(), "Include the missing integration test");

        ChatSession updated = sessionService.getSession(session.id());
        assertEquals(SessionMessageResult.Status.PLAN_REJECTED, result.status());
        assertEquals(2, approvalRequests.size());
        assertEquals(7, client.requests.size(), "A declined update must not start Agent execution");
        assertEquals(SessionPlanState.Status.APPROVED, updated.planState().status());
        assertEquals(approvedBeforeUpdate.revision(), updated.planState().revision());
        assertEquals(approvedBeforeUpdate.plan(), updated.planState().plan());
        assertEquals(approvedBeforeUpdate.originalRequest(), updated.planState().originalRequest());
        assertTrue(result.content().contains("previous approved session plan remains active"));
    }

    @Test
    void shouldRejectUpdateCommandWhenSessionHasNoPlan() {
        ChatSession session = createSession(RunMode.AGENT);
        ApplicationMessageService service = createService(request -> true);

        assertThrows(IllegalStateException.class,
                () -> service.queuePlanCommand(session.id(), PlanCommand.UPDATE));
    }

    @Test
    void shouldRejectPlanCommandsInChatModeAndDuplicateQueuedCommands() {
        ChatSession chatSession = createSession(RunMode.CHAT);
        ApplicationMessageService service = createService(request -> true);
        assertThrows(IllegalStateException.class,
                () -> service.queuePlanCommand(chatSession.id(), PlanCommand.NEW));

        ChatSession planSession = createSession(RunMode.PLAN);
        service.queuePlanCommand(planSession.id(), PlanCommand.NEW);
        assertThrows(IllegalStateException.class,
                () -> service.queuePlanCommand(planSession.id(), PlanCommand.UPDATE));
        assertTrue(service.clearQueuedPlanCommand(planSession.id()));
        assertFalse(service.clearQueuedPlanCommand(planSession.id()));
    }

    @Test
    void shouldPersistTaskFailureInSessionHistoryWhenResearchCannotInspectWorkspace() {
        client.addResponse(finalResponse("I cannot inspect the workspace with the available information."));
        ChatSession session = createSession(RunMode.PLAN);

        assertThrows(IOException.class,
                () -> createService(request -> true).sendMessage(session.id(), TASK));

        ChatSession updated = sessionService.getSession(session.id());
        assertEquals(2, updated.messages().size());
        assertEquals("user", updated.messages().getFirst().role());
        assertEquals("assistant", updated.messages().getLast().role());
        assertTrue(updated.messages().getLast().content().startsWith("Task failed:"));
        assertTrue(approvalRequests.isEmpty());
    }

    private ChatSession createSession(RunMode mode) {
        return sessionService.createSession(mode, workspace, ModelSettings.defaultsFor(ModelProvider.OLLAMA));
    }

    private ApplicationMessageService createService(ApprovalHandler decisionHandler) {
        ChatClientProvider provider = settings -> client;
        ChatService chatService = new ChatService(sessionService, provider);
        CommandExecutor commandExecutor = (command, directory, timeout) ->
                new CommandExecutor.Result(0, "BUILD SUCCESS", false, false);
        ApprovalHandler recordingApprovalHandler = request -> {
            approvalRequests.add(request);
            return decisionHandler.requestApproval(request);
        };
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(
                commandExecutor,
                recordingApprovalHandler
        );
        WorkspaceResearchService researchService = new WorkspaceResearchService(provider, registryFactory, 5);
        PlanTaskService planTaskService = new PlanTaskService(provider, researchService);
        AgentTaskServiceFactory agentFactory = new AgentTaskServiceFactory(
                provider,
                registryFactory,
                5
        );
        TaskManager taskManager = new TaskManager(
                planTaskService,
                agentFactory,
                recordingApprovalHandler,
                new InMemoryTaskRepository()
        );
        return new ApplicationMessageService(sessionService, chatService, taskManager);
    }

    private void addResearchAndPlanResponses() {
        client.addResponse(toolCallResponse("list_directory", Map.of("path", ".")));
        client.addResponse(finalResponse("Observed project: Maven application with src/main and src/test."));
        client.addResponse(planResponse("Use existing controller conventions"));
    }

    private static ChatResponse toolCallResponse(String name, Map<String, Object> arguments) {
        ToolCall call = new ToolCall("research-call", new FunctionCall(0, name, arguments));
        return new ChatResponse(MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(call)), true);
    }

    private static ChatResponse planResponse(String description) {
        ToolCall call = new ToolCall("plan-call", new FunctionCall(0, "submit_plan", Map.of(
                "steps", List.of(Map.of("id", 1, "description", description))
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
