package harness.application.task;

import harness.agent.Agent;
import harness.agent.planning.AgentPlan;
import harness.agent.planning.TaskPlanner;
import harness.application.approval.ApprovalHandler;
import harness.application.approval.ApprovalRequest;

import java.io.IOException;
import java.util.Objects;

/** Coordinates plan creation, explicit user approval, and agent execution. */
public class AgentTaskService {

    private final TaskPlanner taskPlanner;
    private final Agent agent;
    private final ApprovalHandler approvalHandler;

    public AgentTaskService(
            TaskPlanner taskPlanner,
            Agent agent,
            ApprovalHandler approvalHandler
    ) {
        this.taskPlanner = Objects.requireNonNull(taskPlanner, "Task planner must not be null");
        this.agent = Objects.requireNonNull(agent, "Agent must not be null");
        this.approvalHandler = Objects.requireNonNull(approvalHandler, "Approval handler must not be null");
    }

    /**
     * Plans the task, asks for approval, and starts the agent only after approval.
     * A rejected or unavailable approval never invokes the agent.
     */
    public AgentTaskResult executeTask(String userTask) throws IOException {
        if (userTask == null || userTask.isBlank()) {
            throw new IllegalArgumentException("User task must not be empty");
        }

        AgentPlan plan = Objects.requireNonNull(
                taskPlanner.createPlan(userTask),
                "Task planner returned a null plan"
        );
        ApprovalRequest approvalRequest = ApprovalRequest.executePlan(userTask, plan.toPromptText());

        if (!approvalHandler.requestApproval(approvalRequest)) {
            return AgentTaskResult.planRejected(plan);
        }

        String response = agent.run(userTask, plan);
        return AgentTaskResult.completed(plan, response);
    }
}
