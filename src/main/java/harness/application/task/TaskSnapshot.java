package harness.application.task;

import harness.agent.planning.AgentPlan;
import harness.config.RunMode;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Immutable snapshot of task lifecycle and its important user-visible artifacts. */
public record TaskSnapshot(
        UUID id,
        UUID sessionId,
        RunMode mode,
        String userRequest,
        TaskState state,
        String researchSummary,
        List<String> researchToolNames,
        AgentPlan plan,
        Boolean planApproved,
        String response,
        String failure,
        Instant createdAt,
        Instant updatedAt
) {

    public TaskSnapshot {
        Objects.requireNonNull(id, "Task id must not be null");
        Objects.requireNonNull(sessionId, "Session id must not be null");
        Objects.requireNonNull(mode, "Run mode must not be null");
        if (mode == RunMode.CHAT) {
            throw new IllegalArgumentException("Task snapshots are only used for PLAN and AGENT modes");
        }
        if (userRequest == null || userRequest.isBlank()) {
            throw new IllegalArgumentException("Task request must not be empty");
        }
        userRequest = userRequest.trim();
        Objects.requireNonNull(state, "Task state must not be null");
        Objects.requireNonNull(researchToolNames, "Research tool names must not be null");
        researchToolNames = List.copyOf(researchToolNames);
        Objects.requireNonNull(createdAt, "Task creation time must not be null");
        Objects.requireNonNull(updatedAt, "Task update time must not be null");
        if (updatedAt.isBefore(createdAt)) {
            throw new IllegalArgumentException("Task updatedAt must not be before createdAt");
        }
        if (state == TaskState.PLAN_REJECTED && Boolean.TRUE.equals(planApproved)) {
            throw new IllegalArgumentException("A rejected task cannot have an approved plan");
        }
    }

    public static TaskSnapshot create(UUID sessionId, RunMode mode, String userRequest) {
        Instant now = Instant.now();
        return new TaskSnapshot(
                UUID.randomUUID(), sessionId, mode, userRequest, TaskState.NEW,
                null, List.of(), null, null, null, null, now, now
        );
    }

    public TaskSnapshot withState(TaskState newState) {
        return copy(newState, researchSummary, researchToolNames, plan, planApproved, response, failure);
    }

    public TaskSnapshot withResearch(WorkspaceResearchResult research) {
        Objects.requireNonNull(research, "Research result must not be null");
        return copy(state, research.summary(), research.executedToolNames(), plan, planApproved, response, failure);
    }

    public TaskSnapshot withPlan(AgentPlan newPlan) {
        Objects.requireNonNull(newPlan, "Task plan must not be null");
        return copy(state, researchSummary, researchToolNames, newPlan, planApproved, response, failure);
    }

    public TaskSnapshot withPlanApproval(boolean approved) {
        return copy(state, researchSummary, researchToolNames, plan, approved, response, failure);
    }

    public TaskSnapshot withResponse(String newResponse) {
        return copy(state, researchSummary, researchToolNames, plan, planApproved, newResponse, failure);
    }

    public TaskSnapshot withFailure(String reason) {
        if (reason == null || reason.isBlank()) {
            reason = "Unknown task failure";
        }
        return copy(state, researchSummary, researchToolNames, plan, planApproved, response, reason);
    }

    private TaskSnapshot copy(
            TaskState newState,
            String newResearchSummary,
            List<String> newResearchToolNames,
            AgentPlan newPlan,
            Boolean newPlanApproved,
            String newResponse,
            String newFailure
    ) {
        Instant now = Instant.now();
        if (now.isBefore(createdAt)) {
            now = createdAt;
        }
        if (now.isBefore(updatedAt)) {
            now = updatedAt;
        }
        return new TaskSnapshot(
                id, sessionId, mode, userRequest, newState,
                newResearchSummary, newResearchToolNames, newPlan, newPlanApproved,
                newResponse, newFailure, createdAt, now
        );
    }
}
