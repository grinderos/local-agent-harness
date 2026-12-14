package harness.application.task;

import harness.agent.Agent;
import harness.agent.planning.AgentPlan;
import harness.agent.planning.TaskPlanner;
import harness.api.ChatClient;
import harness.application.approval.ApprovalHandler;
import harness.application.approval.ApprovalRequest;
import harness.application.approval.ApprovalType;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.tools.ToolRegistry;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentTaskServiceTest {

    private static final String MODEL = "test-model";
    private static final String USER_TASK = "Add a health endpoint";

    private static final AgentPlan PLAN = new AgentPlan(List.of(
            new AgentPlan.Step(1, "Inspect the existing application structure"),
            new AgentPlan.Step(2, "Implement the health endpoint"),
            new AgentPlan.Step(3, "Run the relevant tests")
    ));

    @Test
    void shouldExecuteAgentOnlyAfterPlanIsApproved() throws IOException {
        RecordingTaskPlanner planner = new RecordingTaskPlanner();
        RecordingAgent agent = new RecordingAgent();
        List<ApprovalRequest> requests = new ArrayList<>();
        ApprovalHandler approvalHandler = request -> {
            requests.add(request);
            return true;
        };

        AgentTaskService service = new AgentTaskService(planner, agent, approvalHandler);

        AgentTaskResult result = service.executeTask(USER_TASK);

        assertEquals(1, planner.invocationCount);
        assertEquals(USER_TASK, planner.receivedTask);
        assertEquals(1, requests.size());
        assertEquals(ApprovalType.EXECUTE_PLAN, requests.getFirst().type());
        assertEquals(USER_TASK, requests.getFirst().details().get("task"));
        assertEquals(PLAN.toPromptText(), requests.getFirst().details().get("plan"));
        assertEquals("APPROVE", requests.getFirst().type().confirmationToken());

        assertEquals(1, agent.invocationCount);
        assertEquals(USER_TASK, agent.receivedTask);
        assertEquals(PLAN, agent.receivedPlan);
        assertEquals(AgentTaskResult.Status.COMPLETED, result.status());
        assertEquals(PLAN, result.plan());
        assertEquals(Optional.of("Task completed"), result.response());
    }

    @Test
    void shouldNotRunAgentWhenPlanIsRejected() throws IOException {
        RecordingTaskPlanner planner = new RecordingTaskPlanner();
        RecordingAgent agent = new RecordingAgent();
        List<ApprovalRequest> requests = new ArrayList<>();

        AgentTaskService service = new AgentTaskService(
                planner,
                agent,
                request -> {
                    requests.add(request);
                    return false;
                }
        );

        AgentTaskResult result = service.executeTask(USER_TASK);

        assertEquals(1, planner.invocationCount);
        assertEquals(1, requests.size());
        assertEquals(AgentTaskResult.Status.PLAN_REJECTED, result.status());
        assertEquals(PLAN, result.plan());
        assertEquals(Optional.empty(), result.response());
        assertEquals(0, agent.invocationCount);
    }

    @Test
    void shouldNotRunAgentWhenApprovalHandlerFails() {
        RecordingTaskPlanner planner = new RecordingTaskPlanner();
        RecordingAgent agent = new RecordingAgent();
        AgentTaskService service = new AgentTaskService(
                planner,
                agent,
                request -> {
                    throw new IllegalStateException("Approval UI is unavailable");
                }
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> service.executeTask(USER_TASK)
        );

        assertEquals("Approval UI is unavailable", exception.getMessage());
        assertEquals(1, planner.invocationCount);
        assertEquals(0, agent.invocationCount);
    }

    @Test
    void shouldNotRequestApprovalWhenPlanningFails() {
        RecordingTaskPlanner planner = new RecordingTaskPlanner();
        planner.failure = new IOException("Planner failed");
        RecordingAgent agent = new RecordingAgent();
        List<ApprovalRequest> requests = new ArrayList<>();

        AgentTaskService service = new AgentTaskService(
                planner,
                agent,
                request -> {
                    requests.add(request);
                    return true;
                }
        );

        IOException exception = assertThrows(IOException.class, () -> service.executeTask(USER_TASK));

        assertEquals("Planner failed", exception.getMessage());
        assertEquals(1, planner.invocationCount);
        assertTrue(requests.isEmpty());
        assertEquals(0, agent.invocationCount);
    }

    @Test
    void shouldRejectBlankTaskBeforeCallingDependencies() {
        RecordingTaskPlanner planner = new RecordingTaskPlanner();
        RecordingAgent agent = new RecordingAgent();
        List<ApprovalRequest> requests = new ArrayList<>();
        AgentTaskService service = new AgentTaskService(
                planner,
                agent,
                request -> {
                    requests.add(request);
                    return true;
                }
        );

        assertThrows(IllegalArgumentException.class, () -> service.executeTask("  "));
        assertEquals(0, planner.invocationCount);
        assertTrue(requests.isEmpty());
        assertEquals(0, agent.invocationCount);
    }

    private static ChatClient unusedClient() {
        return new ChatClient() {
            @Override
            public String model() {
                return MODEL;
            }

            @Override
            public ChatResponse chat(ChatRequest request) throws IOException {
                throw new IOException("Unexpected model request in service unit test");
            }
        };
    }

    private static class RecordingTaskPlanner extends TaskPlanner {

        private int invocationCount;
        private String receivedTask;
        private IOException failure;

        private RecordingTaskPlanner() {
            super(unusedClient(), MODEL);
        }

        @Override
        public AgentPlan createPlan(String userMessage) throws IOException {
            invocationCount++;
            receivedTask = userMessage;
            if (failure != null) {
                throw failure;
            }
            return PLAN;
        }
    }

    private static class RecordingAgent extends Agent {

        private int invocationCount;
        private String receivedTask;
        private AgentPlan receivedPlan;

        private RecordingAgent() {
            super(unusedClient(), new ToolRegistry(List.of()), MODEL, 3);
        }

        @Override
        public String run(String userMessage, AgentPlan plan) {
            invocationCount++;
            receivedTask = userMessage;
            receivedPlan = plan;
            return "Task completed";
        }
    }
}
