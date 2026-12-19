package harness.tools;

import harness.cancellation.CancellationToken;
import harness.model.FunctionDefinition;
import harness.model.ToolDefinition;
import harness.workspace.WorkspaceChangeScope;

import java.util.Map;
import java.util.Objects;

/** Wraps a workspace mutation tool with the exact path scope approved by the user. */
public final class ScopedWorkspaceWriteTool implements AgentTool {

    private final AgentTool delegate;
    private final WorkspaceChangeScope changeScope;
    private final String toolName;

    public ScopedWorkspaceWriteTool(AgentTool delegate, WorkspaceChangeScope changeScope) {
        this.delegate = Objects.requireNonNull(delegate, "Delegate tool must not be null");
        this.changeScope = Objects.requireNonNull(changeScope, "Workspace change scope must not be null");
        ToolDefinition definition = Objects.requireNonNull(delegate.definition(), "Tool definition must not be null");
        FunctionDefinition function = Objects.requireNonNull(definition.function(), "Tool function must not be null");
        this.toolName = Objects.requireNonNull(function.name(), "Tool name must not be null");
    }

    @Override
    public ToolDefinition definition() {
        return delegate.definition();
    }

    @Override
    public ToolCapability capability() {
        return delegate.capability();
    }

    @Override
    public String execute(Map<String, Object> arguments) {
        changeScope.requireAllowed(toolName, requiredPath(arguments));
        return delegate.execute(arguments);
    }

    @Override
    public String execute(Map<String, Object> arguments, CancellationToken cancellationToken) {
        Objects.requireNonNull(cancellationToken, "Cancellation token must not be null");
        cancellationToken.throwIfCancellationRequested();
        changeScope.requireAllowed(toolName, requiredPath(arguments));
        return delegate.execute(arguments, cancellationToken);
    }

    private String requiredPath(Map<String, Object> arguments) {
        Object value = arguments == null ? null : arguments.get("path");
        if (!(value instanceof String path) || path.isBlank()) {
            throw new IllegalArgumentException("Tool argument 'path' must be a non-empty string");
        }
        return path;
    }
}
