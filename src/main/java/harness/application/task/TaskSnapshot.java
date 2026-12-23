package harness.application.task;

import harness.agent.planning.AgentPlan;
import harness.config.RunMode;

import java.time.Instant;
import java.util.ArrayList;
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
        TaskExecutionReport executionReport,
        Instant createdAt,
        Instant updatedAt
) {

    /** Source-compatible constructor retained for callers using the pre-report snapshot shape. */
    public TaskSnapshot(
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
        this(id, sessionId, mode, userRequest, state, researchSummary, researchToolNames,
                plan, planApproved, response, failure,
                defaultExecutionReport(state, createdAt, updatedAt), createdAt, updatedAt);
    }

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
        Objects.requireNonNull(executionReport, "Task execution report must not be null");
        if (state.isTerminal() && executionReport.completionReason() == TaskExecutionReport.CompletionReason.IN_PROGRESS) {
            throw new IllegalArgumentException("A terminal task must have a completed execution report");
        }
        Objects.requireNonNull(createdAt, "Task creation time must not be null");
        Objects.requireNonNull(updatedAt, "Task update time must not be null");
        if (updatedAt.isBefore(createdAt)) {
            throw new IllegalArgumentException("Task updatedAt must not be before createdAt");
        }
        if (state == TaskState.PLAN_REJECTED && Boolean.TRUE.equals(planApproved)) {
            throw new IllegalArgumentException("A rejected task cannot have an approved plan");
        }
        if (executionReport.startedAt().isBefore(createdAt)
                || executionReport.completedAt() != null && executionReport.completedAt().isAfter(updatedAt)) {
            throw new IllegalArgumentException("Task execution report timestamps must be inside the task lifetime");
        }
    }

    private static TaskExecutionReport defaultExecutionReport(TaskState state, Instant createdAt, Instant updatedAt) {
        Objects.requireNonNull(state, "Task state must not be null");
        Objects.requireNonNull(createdAt, "Task creation time must not be null");
        if (!state.isTerminal()) {
            return TaskExecutionReport.inProgress(createdAt);
        }

        TaskExecutionReport.CompletionReason reason = switch (state) {
            case COMPLETED -> TaskExecutionReport.CompletionReason.SUCCESS;
            case PLAN_REJECTED -> TaskExecutionReport.CompletionReason.PLAN_REJECTED;
            case FAILED -> TaskExecutionReport.CompletionReason.FAILED;
            case CANCELLED -> TaskExecutionReport.CompletionReason.CANCELLED;
            case INTERRUPTED -> TaskExecutionReport.CompletionReason.INTERRUPTED;
            case NEW, RESEARCHING, PLANNING, WAITING_APPROVAL, RUNNING ->
                    throw new IllegalArgumentException("Task state is not terminal: " + state);
        };
        List<String> attentionItems = switch (state) {
            case FAILED -> List.of("Task failed; see the task failure field for the diagnostic.");
            case INTERRUPTED -> List.of(
                    "Task was interrupted when the application stopped. It was not resumed automatically.");
            default -> List.of();
        };
        return new TaskExecutionReport(reason, List.of(), List.of(), List.of(), attentionItems,
                createdAt, updatedAt);
    }

    public static TaskSnapshot create(UUID sessionId, RunMode mode, String userRequest) {
        Instant now = Instant.now();
        return new TaskSnapshot(
                UUID.randomUUID(), sessionId, mode, userRequest, TaskState.NEW,
                null, List.of(), null, null, null, null,
                TaskExecutionReport.inProgress(now), now, now
        );
    }

    /**
     * Converts a persisted non-terminal snapshot into a terminal interruption record.
     * Any structured facts already present in the snapshot are retained. The task is never
     * resumed automatically after this transition.
     */
    public TaskSnapshot markInterrupted(String reason) {
        if (state.isTerminal()) {
            return this;
        }

        String interruptionReason = reason == null || reason.isBlank()
                ? "The application stopped before this task completed. It was not resumed automatically."
                : reason.trim();
        Instant interruptedAt = Instant.now();
        if (interruptedAt.isBefore(updatedAt)) {
            interruptedAt = updatedAt;
        }
        if (interruptedAt.isBefore(executionReport.startedAt())) {
            interruptedAt = executionReport.startedAt();
        }

        List<String> attentionItems = new ArrayList<>(executionReport.attentionItems());
        String attentionMessage = "Task was interrupted because the application stopped before completion. "
                + "It was not resumed automatically.";
        if (!attentionItems.contains(attentionMessage)) {
            attentionItems.add(attentionMessage);
        }

        TaskExecutionReport interruptedReport = new TaskExecutionReport(
                TaskExecutionReport.CompletionReason.INTERRUPTED,
                executionReport.toolExecutions(),
                executionReport.fileChanges(),
                executionReport.validations(),
                attentionItems,
                executionReport.startedAt(),
                interruptedAt
        );

        return new TaskSnapshot(
                id, sessionId, mode, userRequest, TaskState.INTERRUPTED,
                researchSummary, researchToolNames, plan, planApproved, response,
                interruptionReason, interruptedReport, createdAt, interruptedAt
        );
    }

    public TaskSnapshot withState(TaskState newState) {
        return copy(newState, researchSummary, researchToolNames, plan, planApproved, response, failure, executionReport);
    }

    public TaskSnapshot withResearch(WorkspaceResearchResult research) {
        Objects.requireNonNull(research, "Research result must not be null");
        return copy(state, research.summary(), research.executedToolNames(), plan, planApproved,
                response, failure, executionReport);
    }

    public TaskSnapshot withPlan(AgentPlan newPlan) {
        Objects.requireNonNull(newPlan, "Task plan must not be null");
        return copy(state, researchSummary, researchToolNames, newPlan, planApproved,
                response, failure, executionReport);
    }

    public TaskSnapshot withPlanApproval(boolean approved) {
        return copy(state, researchSummary, researchToolNames, plan, approved,
                response, failure, executionReport);
    }

    public TaskSnapshot withResponse(String newResponse) {
        return copy(state, researchSummary, researchToolNames, plan, planApproved,
                newResponse, failure, executionReport);
    }

    public TaskSnapshot withFailure(String reason) {
        if (reason == null || reason.isBlank()) {
            reason = "Unknown task failure";
        }
        return copy(state, researchSummary, researchToolNames, plan, planApproved,
                response, reason, executionReport);
    }

    public TaskSnapshot withExecutionReport(TaskExecutionReport report) {
        Objects.requireNonNull(report, "Task execution report must not be null");
        return copy(state, researchSummary, researchToolNames, plan, planApproved,
                response, failure, report);
    }

    private TaskSnapshot copy(
            TaskState newState,
            String newResearchSummary,
            List<String> newResearchToolNames,
            AgentPlan newPlan,
            Boolean newPlanApproved,
            String newResponse,
            String newFailure,
            TaskExecutionReport newExecutionReport
    ) {
        Instant now = Instant.now();
        if (now.isBefore(createdAt)) {
            now = createdAt;
        }
        if (now.isBefore(updatedAt)) {
            now = updatedAt;
        }
        if (newExecutionReport.completedAt() != null && newExecutionReport.completedAt().isAfter(now)) {
            now = newExecutionReport.completedAt();
        }
        if (newState.isTerminal()
                && newExecutionReport.completionReason() == TaskExecutionReport.CompletionReason.IN_PROGRESS) {
            newExecutionReport = defaultExecutionReport(newState, createdAt, now);
        }
        return new TaskSnapshot(
                id, sessionId, mode, userRequest, newState,
                newResearchSummary, newResearchToolNames, newPlan, newPlanApproved,
                newResponse, newFailure, newExecutionReport, createdAt, now
        );
    }
}
