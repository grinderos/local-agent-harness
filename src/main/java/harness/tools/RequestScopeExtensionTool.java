package harness.tools;

import harness.agent.planning.AgentPlan;
import harness.application.approval.ApprovalHandler;
import harness.application.approval.ApprovalRequest;
import harness.cancellation.CancellationToken;
import harness.model.FunctionDefinition;
import harness.model.ToolDefinition;
import harness.workspace.WorkspaceChangeScope;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** Requests explicit user approval before adding files to the active Agent write scope. */
public final class RequestScopeExtensionTool implements AgentTool {

    private static final int MAX_REASON_CHARACTERS = 500;
    private static final ToolDefinition DEFINITION = new ToolDefinition(
            "function",
            new FunctionDefinition(
                    "request_scope_extension",
                    "Request explicit user permission to modify additional workspace files outside the current "
                            + "approved plan scope. Provide only exact workspace-relative file paths and a concise "
                            + "reason. The user must type ALLOW. This tool does not modify files. Do not attempt "
                            + "to modify requested files unless this tool returns that the scope was approved. "
                            + "The total active scope cannot exceed 32 files.",
                    Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "paths", Map.of(
                                            "type", "array",
                                            "items", Map.of("type", "string"),
                                            "minItems", 1,
                                            "maxItems", AgentPlan.MAX_ALLOWED_FILES,
                                            "description", "Exact additional workspace-relative file paths"
                                    ),
                                    "reason", Map.of(
                                            "type", "string",
                                            "minLength", 1,
                                            "maxLength", MAX_REASON_CHARACTERS,
                                            "description", "Why each additional file is required for the approved task"
                                    )
                            ),
                            "required", List.of("paths", "reason")
                    )
            )
    );

    private final WorkspaceChangeScope changeScope;
    private final ApprovalHandler approvalHandler;
    private final ScopeExtensionCommitter extensionCommitter;

    public RequestScopeExtensionTool(
            WorkspaceChangeScope changeScope,
            ApprovalHandler approvalHandler,
            ScopeExtensionCommitter extensionCommitter
    ) {
        this.changeScope = Objects.requireNonNull(changeScope, "Workspace change scope must not be null");
        this.approvalHandler = Objects.requireNonNull(approvalHandler, "Approval handler must not be null");
        this.extensionCommitter = Objects.requireNonNull(
                extensionCommitter, "Scope extension committer must not be null");
    }

    @Override
    public ToolDefinition definition() {
        return DEFINITION;
    }

    @Override
    public ToolCapability capability() {
        return ToolCapability.REQUEST_SCOPE_EXTENSION;
    }

    @Override
    public String execute(Map<String, Object> arguments) {
        return execute(arguments, CancellationToken.none());
    }

    @Override
    public String execute(Map<String, Object> arguments, CancellationToken cancellationToken) {
        Objects.requireNonNull(cancellationToken, "Cancellation token must not be null");
        cancellationToken.throwIfCancellationRequested();

        List<String> requestedPaths = requiredPaths(arguments);
        String reason = requiredReason(arguments);
        List<String> validatedPaths = changeScope.validateAdditionalPaths(requestedPaths);
        ApprovalRequest request = ApprovalRequest.extendFileScope(
                validatedPaths,
                reason,
                changeScope.allowedFileCount(),
                AgentPlan.MAX_ALLOWED_FILES
        );

        boolean approved = approvalHandler.requestApproval(request, cancellationToken);
        cancellationToken.throwIfCancellationRequested();
        if (!approved) {
            return "Scope extension rejected by user. No additional files were authorized.";
        }

        List<String> committedPaths = changeScope.extendAfterApproval(validatedPaths, () -> {
            cancellationToken.throwIfCancellationRequested();
            extensionCommitter.commit(validatedPaths, reason);
        });
        cancellationToken.throwIfCancellationRequested();

        return "Scope extension approved. The following additional files are now authorized for this Agent task:"
                + System.lineSeparator()
                + committedPaths.stream().map(path -> "- " + path).collect(Collectors.joining(System.lineSeparator()));
    }

    private List<String> requiredPaths(Map<String, Object> arguments) {
        Object value = arguments == null ? null : arguments.get("paths");
        if (!(value instanceof List<?> paths) || paths.isEmpty()) {
            throw new IllegalArgumentException("Tool argument 'paths' must be a non-empty array of file paths");
        }
        if (paths.stream().anyMatch(path -> !(path instanceof String string) || string.isBlank())) {
            throw new IllegalArgumentException("Tool argument 'paths' must contain only non-empty strings");
        }
        return paths.stream().map(String.class::cast).toList();
    }

    private String requiredReason(Map<String, Object> arguments) {
        Object value = arguments == null ? null : arguments.get("reason");
        if (!(value instanceof String reason) || reason.isBlank()) {
            throw new IllegalArgumentException("Tool argument 'reason' must be a non-empty string");
        }
        String normalized = reason.trim();
        if (normalized.length() > MAX_REASON_CHARACTERS
                || normalized.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Tool argument 'reason' must be plain text of at most "
                    + MAX_REASON_CHARACTERS + " characters");
        }
        return normalized;
    }
}
