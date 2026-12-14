package harness.tools;

import harness.model.ToolDefinition;

import java.util.Map;

/** Contract for an executable tool exposed to the language model. */
public interface AgentTool {

    /** Returns the tool schema sent to the language model. */
    ToolDefinition definition();

    /**
     * Returns the capability required by this tool.
     * Built-in tools are classified by their stable function name. Custom tools
     * must override this method and declare their capability explicitly.
     */
    default ToolCapability capability() {
        ToolDefinition toolDefinition = definition();
        if (toolDefinition == null || toolDefinition.function() == null) {
            throw new IllegalStateException("Tool definition and function must not be null to resolve capability");
        }
        return ToolCapability.forToolName(toolDefinition.function().name());
    }

    /** Executes the tool with model-supplied arguments. */
    String execute(Map<String, Object> arguments);
}
