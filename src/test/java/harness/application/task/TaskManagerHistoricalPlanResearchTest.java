package harness.application.task;

import harness.agent.planning.AgentPlan;
import harness.api.ChatClient;
import harness.application.approval.ApprovalHandler;
import harness.application.session.ChatSession;
import harness.application.session.SessionPlanState;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.execution.CommandExecutor;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.persistence.task.InMemoryTaskRepository;
import harness.tools.WorkspaceToolRegistryFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskManagerHistoricalPlanResearchTest {

    private static final String MODEL = "task-manager-historical-plan-test";
    private static final String HISTORICAL_RESEARCH =
            "Old research observed that HealthController did not exist and Maven tests failed.";

    @TempDir
    Path workspace;

    @Test
    void shouldPassStoredPlanResearchAsHistoricalContextWithoutPersistingItAsFreshTaskResearch() throws IOException {
        CapturingClient client = new CapturingClient();
        var provider = (harness.api.ChatClientProvider) settings -> client;
        ApprovalHandler approvals = ApprovalHandler.denyAll();
        CommandExecutor unusedExecutor = (command, directory, timeout) ->
                new CommandExecutor.Result(0, "BUILD SUCCESS", false, false);
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(
                unusedExecutor, approvals);
        WorkspaceResearchService researchService = new WorkspaceResearchService(provider, registryFactory, 5);
        PlanTaskService planTaskService = new PlanTaskService(provider, researchService);
        AgentTaskServiceFactory agentFactory = new AgentTaskServiceFactory(provider, registryFactory, 5);
        InMemoryTaskRepository repository = new InMemoryTaskRepository();
        TaskManager manager = new TaskManager(planTaskService, agentFactory, approvals, repository);

        AgentPlan approvedPlan = new AgentPlan(
                List.of(new AgentPlan.Step(1, "Implement the endpoint")),
                List.of("src/main/java/demo/HealthController.java"));
        SessionPlanState approvedState = SessionPlanState.draft(
                "Add a health endpoint", approvedPlan, HISTORICAL_RESEARCH, List.of("read_file", "maven"))
                .approve();
        ChatSession session = ChatSession.create(
                RunMode.AGENT, workspace, ModelSettings.defaultsFor(ModelProvider.OLLAMA))
                .withPlanState(approvedState);

        TaskSnapshot result = manager.executeAgentTask(
                session, "Add a focused health endpoint test", List.of(), null, ignored -> { });

        assertEquals(TaskState.COMPLETED, result.state());
        assertNull(result.researchSummary(),
                "A continuation without Research must not store the plan's old summary as fresh task research");
        assertTrue(result.researchToolNames().isEmpty());

        String executionRequest = client.request.messages().stream()
                .filter(message -> "user".equals(message.role()))
                .map(ChatMessage::content)
                .filter(content -> content != null && content.contains("User task (primary instruction"))
                .findFirst().orElseThrow();
        assertTrue(executionRequest.contains("HISTORICAL RESEARCH STORED WITH A SESSION PLAN"));
        assertTrue(executionRequest.contains("not a current observation"));
        assertTrue(executionRequest.contains(HISTORICAL_RESEARCH));
        assertTrue(executionRequest.contains("The current user request is the primary instruction"));
        assertEquals(1, repository.findBySessionId(session.id()).size());
    }

    private static final class CapturingClient implements ChatClient {
        private ChatRequest request;

        @Override
        public String model() {
            return MODEL;
        }

        @Override
        public ChatResponse chat(ChatRequest request) throws IOException {
            this.request = request;
            return new ChatResponse(MODEL, ChatMessage.assistant("The requested task is complete."), true);
        }
    }
}
