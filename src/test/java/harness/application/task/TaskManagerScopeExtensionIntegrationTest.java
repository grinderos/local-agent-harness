package harness.application.task;

import harness.agent.planning.AgentPlan;
import harness.api.ChatClient;
import harness.application.approval.ApprovalHandler;
import harness.application.approval.ApprovalRequest;
import harness.application.approval.ApprovalType;
import harness.application.session.ChatSession;
import harness.application.session.SessionPlanState;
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
import java.util.Queue;
import java.util.concurrent.atomic.AtomicReference;

import static harness.application.task.TaskExecutionReport.ChangeType;
import static harness.application.task.TaskExecutionReport.Phase;
import static harness.application.task.TaskExecutionReport.ToolOutcome;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskManagerScopeExtensionIntegrationTest {

    private static final String MODEL = "scope-extension-integration-test";

    @TempDir
    Path workspace;

    @Test
    void shouldPersistApprovedExtensionAndUseItForSubsequentWriteInTheSameAgentRun() throws IOException {
        Files.writeString(workspace.resolve("additional.txt"), "before");
        AgentPlan initialPlan = new AgentPlan(
                List.of(new AgentPlan.Step(1, "Apply the requested service change")),
                List.of("src/main/java/demo/Service.java"));
        SessionPlanState initialState = SessionPlanState.draft(
                "Update the service", initialPlan,
                "The workspace contains the service and its existing tests.", List.of("read_file"))
                .approve();
        ChatSession session = ChatSession.create(
                RunMode.AGENT, workspace, ModelSettings.defaultsFor(ModelProvider.OLLAMA))
                .withPlanState(initialState);

        FakeChatClient client = new FakeChatClient(
                toolCall("scope-1", "request_scope_extension", Map.of(
                        "paths", List.of("additional.txt"),
                        "reason", "The service change also requires updating its companion file."
                )),
                toolCall("write-1", "write_file", Map.of(
                        "path", "additional.txt", "content", "after"
                )),
                finalResponse("The additional file was updated after scope approval.")
        );
        List<ApprovalRequest> approvalRequests = new ArrayList<>();
        ApprovalHandler approvals = request -> {
            approvalRequests.add(request);
            return request.type() == ApprovalType.EXTEND_FILE_SCOPE;
        };
        CommandExecutor unusedExecutor = (command, directory, timeout) -> {
            throw new AssertionError("This scenario must not invoke Maven or Git processes");
        };
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(unusedExecutor, approvals);
        WorkspaceResearchService researchService = new WorkspaceResearchService(settings -> client, registryFactory, 5);
        PlanTaskService planTaskService = new PlanTaskService(settings -> client, researchService);
        AgentTaskServiceFactory agentFactory = new AgentTaskServiceFactory(settings -> client, registryFactory, 5);
        TaskManager taskManager = new TaskManager(
                planTaskService, agentFactory, approvals, new InMemoryTaskRepository());
        AtomicReference<SessionPlanState> latestSessionPlan = new AtomicReference<>(initialState);

        TaskSnapshot result = taskManager.executeAgentTask(
                session, "Update the service and its companion file", List.of(), null, latestSessionPlan::set);

        assertEquals(TaskState.COMPLETED, result.state());
        assertEquals("after", Files.readString(workspace.resolve("additional.txt")));
        assertEquals(1, approvalRequests.size());
        assertEquals(ApprovalType.EXTEND_FILE_SCOPE, approvalRequests.getFirst().type());
        assertEquals("ALLOW", approvalRequests.getFirst().type().confirmationToken());
        assertTrue(client.requests.getFirst().tools().stream().anyMatch(tool ->
                "request_scope_extension".equals(tool.function().name())));

        SessionPlanState updatedState = latestSessionPlan.get();
        assertTrue(updatedState.isApproved());
        assertEquals(initialState.revision(), updatedState.revision());
        assertTrue(updatedState.plan().allowedFileChanges().contains("additional.txt"));
        assertEquals(1, updatedState.scopeExtensions().size());
        assertEquals(List.of("additional.txt"), updatedState.scopeExtensions().getFirst().paths());
        assertEquals("The service change also requires updating its companion file.",
                updatedState.scopeExtensions().getFirst().reason());

        assertTrue(result.plan().allowedFileChanges().contains("additional.txt"),
                "The terminal TaskSnapshot must show the final approved scope");
        assertTrue(result.executionReport().toolExecutions().stream().anyMatch(tool ->
                tool.phase() == Phase.AGENT_EXECUTION
                        && "request_scope_extension".equals(tool.toolName())
                        && tool.outcome() == ToolOutcome.SUCCEEDED));
        assertTrue(result.executionReport().toolExecutions().stream().anyMatch(tool ->
                "write_file".equals(tool.toolName()) && tool.outcome() == ToolOutcome.SUCCEEDED));
        assertEquals(ChangeType.UPDATED, result.executionReport().fileChanges().getFirst().type());
        assertEquals("additional.txt", result.executionReport().fileChanges().getFirst().path());
    }

    private static ChatResponse toolCall(String id, String name, Map<String, Object> arguments) {
        ToolCall call = new ToolCall(id, new FunctionCall(0, name, arguments));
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
                throw new IOException("No fake model response configured");
            }
            return response;
        }
    }
}
