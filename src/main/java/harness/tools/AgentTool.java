package harness.tools;

import harness.cancellation.CancellationToken;
import harness.model.ToolDefinition;

import java.util.Map;
import java.util.Objects;

/** Contract for an executable tool exposed to the language model. */
public interface AgentTool {

    ToolDefinition definition();

    default ToolCapability capability() {
        ToolDefinition toolDefinition = definition();
        if (toolDefinition == null || toolDefinition.function() == null) {
            throw new IllegalStateException("Tool definition and function must not be null to resolve capability");
        }
        return ToolCapability.forToolName(toolDefinition.function().name());
    }

    String execute(Map<String, Object> arguments);

    /** Cancellation-aware compatibility overload for tools with interruptible operations. */
    default String execute(Map<String, Object> arguments, CancellationToken cancellationToken) {
        Objects.requireNonNull(cancellationToken, "Cancellation token must not be null");
        cancellationToken.throwIfCancellationRequested();
        String result = execute(arguments);
        cancellationToken.throwIfCancellationRequested();
        return result;
    }
}
