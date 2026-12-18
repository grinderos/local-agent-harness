package harness.application.session;

import harness.agent.planning.AgentPlan;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The current plan lifecycle state owned by a conversation session.
 *
 * <p>A task snapshot remains the immutable history of one execution attempt. This state is the
 * session-level source of truth used when a later message continues, approves or revises a plan.</p>
 */
public record SessionPlanState(
        String originalRequest,
        AgentPlan plan,
        Status status,
        int revision,
        String researchSummary,
        List<String> researchToolNames,
        List<ScopeExtension> scopeExtensions,
        Instant updatedAt
) {

    public SessionPlanState {
        if (originalRequest == null || originalRequest.isBlank()) {
            throw new IllegalArgumentException("Original plan request must not be empty");
        }
        originalRequest = originalRequest.trim();
        Objects.requireNonNull(plan, "Session plan must not be null");
        Objects.requireNonNull(status, "Session plan status must not be null");
        if (revision <= 0) {
            throw new IllegalArgumentException("Plan revision must be positive");
        }
        if (researchSummary == null || researchSummary.isBlank()) {
            throw new IllegalArgumentException("Plan research summary must not be empty");
        }
        researchSummary = researchSummary.trim();
        Objects.requireNonNull(researchToolNames, "Research tool names must not be null");
        researchToolNames = List.copyOf(researchToolNames);
        if (researchToolNames.stream().anyMatch(name -> name == null || name.isBlank())) {
            throw new IllegalArgumentException("Research tool names must not contain null or blank values");
        }
        Objects.requireNonNull(scopeExtensions, "Scope extensions must not be null");
        scopeExtensions = List.copyOf(scopeExtensions);
        if (scopeExtensions.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Scope extensions must not contain null values");
        }
        Objects.requireNonNull(updatedAt, "Plan update time must not be null");
    }

    /** Creates the first unapproved plan for a session. */
    public static SessionPlanState draft(
            String originalRequest,
            AgentPlan plan,
            String researchSummary,
            List<String> researchToolNames
    ) {
        return new SessionPlanState(
                originalRequest,
                plan,
                Status.DRAFT,
                1,
                researchSummary,
                researchToolNames,
                List.of(),
                Instant.now()
        );
    }

    /** Marks this exact revision as approved; approval does not alter its revision or scope. */
    public SessionPlanState approve() {
        if (status == Status.APPROVED) {
            return this;
        }
        return copy(plan, Status.APPROVED, revision, researchSummary, researchToolNames, scopeExtensions);
    }

    /**
     * Replaces the plan with a new draft revision while retaining the original session objective.
     * The new revision must be approved before AGENT can use its file scope.
     */
    public SessionPlanState reviseDraft(
            AgentPlan revisedPlan,
            String revisedResearchSummary,
            List<String> revisedResearchToolNames
    ) {
        return copy(
                Objects.requireNonNull(revisedPlan, "Revised plan must not be null"),
                Status.DRAFT,
                Math.addExact(revision, 1),
                revisedResearchSummary,
                revisedResearchToolNames,
                List.of()
        );
    }

    /**
     * Extends an approved plan's file scope after an explicit user approval.
     * The caller must perform workspace path validation and obtain user approval before calling this method.
     */
    public SessionPlanState withApprovedScopeExtension(List<String> additionalPaths, String reason) {
        if (status != Status.APPROVED) {
            throw new IllegalStateException("Only an approved plan can be extended during Agent execution");
        }
        Objects.requireNonNull(additionalPaths, "Additional paths must not be null");
        if (additionalPaths.isEmpty()) {
            throw new IllegalArgumentException("At least one additional path must be supplied");
        }

        List<String> combinedPaths = new ArrayList<>(plan.allowedFileChanges());
        Set<String> uniquePaths = new HashSet<>(combinedPaths);
        for (String path : additionalPaths) {
            if (path == null || path.isBlank()) {
                throw new IllegalArgumentException("Additional file paths must not be empty");
            }
            String normalized = path.trim().replace('\\', '/');
            if (!uniquePaths.add(normalized)) {
                throw new IllegalArgumentException("File is already present in the approved scope: " + normalized);
            }
            combinedPaths.add(normalized);
        }

        AgentPlan expandedPlan = new AgentPlan(plan.steps(), combinedPaths);
        List<ScopeExtension> extensions = new ArrayList<>(scopeExtensions);
        extensions.add(new ScopeExtension(additionalPaths, reason, Instant.now()));
        return copy(expandedPlan, status, revision, researchSummary, researchToolNames, extensions);
    }

    public boolean isApproved() {
        return status == Status.APPROVED;
    }

    private SessionPlanState copy(
            AgentPlan newPlan,
            Status newStatus,
            int newRevision,
            String newResearchSummary,
            List<String> newResearchToolNames,
            List<ScopeExtension> newScopeExtensions
    ) {
        return new SessionPlanState(
                originalRequest,
                newPlan,
                newStatus,
                newRevision,
                newResearchSummary,
                newResearchToolNames,
                newScopeExtensions,
                Instant.now()
        );
    }

    public enum Status {
        DRAFT,
        APPROVED
    }

    /** Audit entry for one user-approved extension of the active file scope. */
    public record ScopeExtension(List<String> paths, String reason, Instant approvedAt) {

        public ScopeExtension {
            Objects.requireNonNull(paths, "Scope extension paths must not be null");
            paths = List.copyOf(paths);
            if (paths.isEmpty() || paths.stream().anyMatch(path -> path == null || path.isBlank())) {
                throw new IllegalArgumentException("Scope extension must contain non-empty paths");
            }
            if (reason == null || reason.isBlank()) {
                throw new IllegalArgumentException("Scope extension reason must not be empty");
            }
            reason = reason.trim();
            Objects.requireNonNull(approvedAt, "Scope extension approval time must not be null");
        }
    }
}
