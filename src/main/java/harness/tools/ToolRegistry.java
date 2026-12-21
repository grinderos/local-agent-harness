package harness.tools;

import harness.cancellation.CancellationToken;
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
            FunctionDefinition function = Objects.requireNonNull(
                    definition.function(), "Function definition must not be null");
            String name = function.name();
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("Tool name must not be empty");
            }
            ToolCapability capability = Objects.requireNonNull(tool.capability(), "Tool capability must not be null");
            if (registry.putIfAbsent(name, new RegisteredTool(tool, capability)) != null) {
                throw new IllegalArgumentException("Duplicate tool name: " + name);
            }
        }
        this.tools = Collections.unmodifiableMap(registry);
    }

    public List<ToolDefinition> getDefinitions(ToolPolicy policy) {
        Objects.requireNonNull(policy, "Tool policy must not be null");
        return tools.values().stream()
                .filter(registered -> policy.allows(registered.capability()))
                .map(registered -> registered.tool().definition())
                .toList();
    }

    /** Returns whether the registered tool is a pure inspection operation whose result may be deduplicated. */
    public boolean supportsResultDeduplication(String toolName) {
        RegisteredTool registeredTool = tools.get(toolName);
        return registeredTool != null && registeredTool.capability().supportsResultDeduplication();
    }

    public String execute(ToolCall toolCall, ToolPolicy policy) {
        return execute(toolCall, policy, CancellationToken.none());
    }

    /** Dispatches a tool only after policy and cancellation checks. */
    public String execute(ToolCall toolCall, ToolPolicy policy, CancellationToken cancellationToken) {
        Objects.requireNonNull(policy, "Tool policy must not be null");
        Objects.requireNonNull(cancellationToken, "Cancellation token must not be null");
        cancellationToken.throwIfCancellationRequested();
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
        String result = registeredTool.tool().execute(function.arguments(), cancellationToken);
        cancellationToken.throwIfCancellationRequested();
        return result;
    }

    private record RegisteredTool(AgentTool tool, ToolCapability capability) {
    }
}
