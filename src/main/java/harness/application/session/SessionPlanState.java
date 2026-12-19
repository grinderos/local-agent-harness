package harness.application.session;

import harness.agent.planning.AgentPlan;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable plan lifecycle state owned by a conversation session.
 *
 * <p>The current revision may be a DRAFT while {@code approvedRevision} retains the last
 * accepted revision. This lets the user review a proposed replacement without revoking the
 * plan that is currently authorized for execution.</p>
 */
public record SessionPlanState(
        String originalRequest,
        AgentPlan plan,
        Status status,
        int revision,
        String researchSummary,
        List<String> researchToolNames,
        List<ScopeExtension> scopeExtensions,
        Instant updatedAt,
        ApprovedRevision approvedRevision
) {

    /** Source-compatible constructor for the original Stage 1 state shape. */
    public SessionPlanState(
            String originalRequest,
            AgentPlan plan,
            Status status,
            int revision,
            String researchSummary,
            List<String> researchToolNames,
            List<ScopeExtension> scopeExtensions,
            Instant updatedAt
    ) {
        this(originalRequest, plan, status, revision, researchSummary, researchToolNames,
                scopeExtensions, updatedAt,
                status == Status.APPROVED
                        ? ApprovedRevision.from(originalRequest, plan, revision, researchSummary,
                                researchToolNames, scopeExtensions, updatedAt)
                        : null);
    }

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
        if (status == Status.APPROVED) {
            if (approvedRevision == null) {
                approvedRevision = ApprovedRevision.from(originalRequest, plan, revision,
                        researchSummary, researchToolNames, scopeExtensions, updatedAt);
            } else if (!approvedRevision.originalRequest().equals(originalRequest)
                    || !approvedRevision.plan().equals(plan)
                    || approvedRevision.revision() != revision
                    || !approvedRevision.researchSummary().equals(researchSummary)
                    || !approvedRevision.researchToolNames().equals(researchToolNames)
                    || !approvedRevision.scopeExtensions().equals(scopeExtensions)) {
                throw new IllegalArgumentException(
                        "An approved session plan must match its accepted revision snapshot");
            }
        } else if (approvedRevision != null && approvedRevision.revision() >= revision) {
            throw new IllegalArgumentException(
                    "A draft revision must be newer than its previous approved revision");
        }
    }

    /** Creates the first unapproved plan for a session. */
    public static SessionPlanState draft(
            String originalRequest,
            AgentPlan plan,
            String researchSummary,
            List<String> researchToolNames
    ) {
        return new SessionPlanState(
                originalRequest, plan, Status.DRAFT, 1, researchSummary,
                researchToolNames, List.of(), Instant.now(), null
        );
    }

    /** Marks this exact revision as approved; approval does not alter its revision or file scope. */
    public SessionPlanState approve() {
        if (status == Status.APPROVED) {
            return this;
        }
        Instant now = Instant.now();
        ApprovedRevision accepted = ApprovedRevision.from(originalRequest, plan, revision,
                researchSummary, researchToolNames, scopeExtensions, now);
        return new SessionPlanState(originalRequest, plan, Status.APPROVED, revision,
                researchSummary, researchToolNames, scopeExtensions, now, accepted);
    }

    /**
     * Creates a revised draft while preserving the original session objective and last approved
     * revision. The revised file list starts from the planner's fresh allowlist; old extensions
     * are intentionally not inherited.
     */
    public SessionPlanState reviseDraft(
            AgentPlan revisedPlan,
            String revisedResearchSummary,
            List<String> revisedResearchToolNames
    ) {
        return copyDraft(originalRequest, revisedPlan, revisedResearchSummary, revisedResearchToolNames,
                Math.addExact(revision, 1), approvedRevision);
    }

    /**
     * Creates a new plan objective in the same session. The last accepted plan remains active
     * until this new revision is explicitly approved.
     */
    public SessionPlanState newDraft(
            String newOriginalRequest,
            AgentPlan newPlan,
            String newResearchSummary,
            List<String> newResearchToolNames
    ) {
        return copyDraft(newOriginalRequest, newPlan, newResearchSummary, newResearchToolNames,
                Math.addExact(revision, 1), approvedRevision);
    }

    /**
     * Rejects the current draft. If a previously approved revision exists, it becomes current
     * again. With no accepted revision, the initial draft is retained for another approval attempt.
     */
    public SessionPlanState rejectDraft() {
        if (status != Status.DRAFT || approvedRevision == null) {
            return this;
        }
        return new SessionPlanState(
                approvedRevision.originalRequest(), approvedRevision.plan(), Status.APPROVED,
                approvedRevision.revision(), approvedRevision.researchSummary(),
                approvedRevision.researchToolNames(), approvedRevision.scopeExtensions(),
                Instant.now(), approvedRevision
        );
    }

    /** Returns the accepted plan, or null when the session has no accepted revision yet. */
    public AgentPlan activePlan() {
        if (status == Status.APPROVED) {
            return plan;
        }
        return approvedRevision == null ? null : approvedRevision.plan();
    }

    public String activeOriginalRequest() {
        if (status == Status.APPROVED) {
            return originalRequest;
        }
        return approvedRevision == null ? null : approvedRevision.originalRequest();
    }

    public String activeResearchSummary() {
        if (status == Status.APPROVED) {
            return researchSummary;
        }
        return approvedRevision == null ? null : approvedRevision.researchSummary();
    }

    public List<String> activeResearchToolNames() {
        if (status == Status.APPROVED) {
            return researchToolNames;
        }
        return approvedRevision == null ? List.of() : approvedRevision.researchToolNames();
    }

    public List<ScopeExtension> activeScopeExtensions() {
        if (status == Status.APPROVED) {
            return scopeExtensions;
        }
        return approvedRevision == null ? List.of() : approvedRevision.scopeExtensions();
    }

    public boolean hasApprovedRevision() {
        return status == Status.APPROVED || approvedRevision != null;
    }

    public boolean hasDraftRevision() {
        return status == Status.DRAFT;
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
        return copyApproved(expandedPlan, researchSummary, researchToolNames, extensions);
    }

    public boolean isApproved() {
        return status == Status.APPROVED;
    }

    private SessionPlanState copyDraft(
            String newOriginalRequest,
            AgentPlan newPlan,
            String newResearchSummary,
            List<String> newResearchToolNames,
            int newRevision,
            ApprovedRevision previousApprovedRevision
    ) {
        return new SessionPlanState(
                newOriginalRequest,
                Objects.requireNonNull(newPlan, "Draft plan must not be null"),
                Status.DRAFT,
                newRevision,
                newResearchSummary,
                newResearchToolNames,
                List.of(),
                Instant.now(),
                previousApprovedRevision
        );
    }

    private SessionPlanState copyApproved(
            AgentPlan newPlan,
            String newResearchSummary,
            List<String> newResearchToolNames,
            List<ScopeExtension> newScopeExtensions
    ) {
        Instant now = Instant.now();
        ApprovedRevision accepted = ApprovedRevision.from(originalRequest, newPlan, revision,
                newResearchSummary, newResearchToolNames, newScopeExtensions, now);
        return new SessionPlanState(originalRequest, newPlan, Status.APPROVED, revision,
                newResearchSummary, newResearchToolNames, newScopeExtensions, now, accepted);
    }

    public enum Status {
        DRAFT,
        APPROVED
    }

    /** Immutable snapshot of the last plan revision explicitly accepted by the user. */
    public record ApprovedRevision(
            String originalRequest,
            AgentPlan plan,
            int revision,
            String researchSummary,
            List<String> researchToolNames,
            List<ScopeExtension> scopeExtensions,
            Instant updatedAt
    ) {
        public ApprovedRevision {
            if (originalRequest == null || originalRequest.isBlank()) {
                throw new IllegalArgumentException("Approved original request must not be empty");
            }
            originalRequest = originalRequest.trim();
            Objects.requireNonNull(plan, "Approved plan must not be null");
            if (revision <= 0) {
                throw new IllegalArgumentException("Approved plan revision must be positive");
            }
            if (researchSummary == null || researchSummary.isBlank()) {
                throw new IllegalArgumentException("Approved research summary must not be empty");
            }
            researchSummary = researchSummary.trim();
            Objects.requireNonNull(researchToolNames, "Approved research tool names must not be null");
            researchToolNames = List.copyOf(researchToolNames);
            Objects.requireNonNull(scopeExtensions, "Approved scope extensions must not be null");
            scopeExtensions = List.copyOf(scopeExtensions);
            Objects.requireNonNull(updatedAt, "Approved revision update time must not be null");
        }

        private static ApprovedRevision from(
                String originalRequest,
                AgentPlan plan,
                int revision,
                String researchSummary,
                List<String> researchToolNames,
                List<ScopeExtension> scopeExtensions,
                Instant updatedAt
        ) {
            return new ApprovedRevision(originalRequest, plan, revision, researchSummary,
                    researchToolNames, scopeExtensions, updatedAt);
        }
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
