package harness.tools;

import harness.model.FunctionCall;
import harness.model.FunctionDefinition;
import harness.model.ToolCall;
import harness.model.ToolDefinition;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Registration, lookup and policy-aware dispatch of agent tools. */
public class ToolRegistry {

    private final Map<String, RegisteredTool> tools;

    public ToolRegistry(List<AgentTool> registeredTools) {
        Objects.requireNonNull(registeredTools, "Registered tools must not be null");

        Map<String, RegisteredTool> registry = new LinkedHashMap<>();

        for (AgentTool tool : registeredTools) {
            Objects.requireNonNull(tool, "Tool must not be null");
            ToolDefinition definition = Objects.requireNonNull(tool.definition(), "Tool definition must not be null");
            FunctionDefinition function = Objects.requireNonNull(definition.function(), "Function definition must not be null");

            String name = function.name();
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("Tool name must not be empty");
            }

            ToolCapability capability = Objects.requireNonNull(tool.capability(), "Tool capability must not be null");
            RegisteredTool registeredTool = new RegisteredTool(tool, capability);

            if (registry.putIfAbsent(name, registeredTool) != null) {
                throw new IllegalArgumentException("Duplicate tool name: " + name);
            }
        }

        this.tools = Collections.unmodifiableMap(registry);
    }

    /** Returns only the schemas permitted by the supplied policy. */
    public List<ToolDefinition> getDefinitions(ToolPolicy policy) {
        Objects.requireNonNull(policy, "Tool policy must not be null");

        return tools.values()
                .stream()
                .filter(registered -> policy.allows(registered.capability()))
                .map(registered -> registered.tool().definition())
                .toList();
    }

    /**
     * Executes a model-requested tool after checking its capability.
     * This dispatch check is required even when the tool schema was hidden
     * from the model by {@link #getDefinitions(ToolPolicy)}.
     */
    public String execute(ToolCall toolCall, ToolPolicy policy) {
        Objects.requireNonNull(policy, "Tool policy must not be null");

        if (toolCall == null || toolCall.function() == null) {
            throw new IllegalArgumentException("Invalid tool call");
        }

        FunctionCall function = toolCall.function();
        String name = function.name();

        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Tool name must not be empty");
        }

        RegisteredTool registeredTool = tools.get(name);
        if (registeredTool == null) {
            throw new IllegalArgumentException("Unknown tool: " + name);
        }

        if (!policy.allows(registeredTool.capability())) {
            throw new ToolPermissionDeniedException(name, registeredTool.capability(), policy);
        }

        return registeredTool.tool().execute(function.arguments());
    }

    private record RegisteredTool(AgentTool tool, ToolCapability capability) {
    }
}
