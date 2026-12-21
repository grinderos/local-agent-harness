package harness.application.task;

import harness.agent.planning.AgentPlan;

import java.util.Objects;
import java.util.Optional;

/** Result of the plan approval and execution workflow for one agent task. */
public record AgentTaskResult(
        Status status,
        AgentPlan plan,
        Optional<String> response
) {

    public AgentTaskResult {
        Objects.requireNonNull(status, "Task result status must not be null");
        Objects.requireNonNull(plan, "Task plan must not be null");
        Objects.requireNonNull(response, "Task response must not be null");

        if (status == Status.PLAN_REJECTED && response.isPresent()) {
            throw new IllegalArgumentException("A rejected plan cannot have an agent response");
        }
    }

    public static AgentTaskResult planRejected(AgentPlan plan) {
        return new AgentTaskResult(Status.PLAN_REJECTED, plan, Optional.empty());
    }

    public static AgentTaskResult completed(AgentPlan plan, String response) {
        return new AgentTaskResult(Status.COMPLETED, plan, Optional.ofNullable(response));
    }

    public enum Status {
        PLAN_REJECTED,
        COMPLETED
    }
}
