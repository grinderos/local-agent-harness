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

/**
 * Регистрация, поиск и маршрутизация инструментов
 */
public class ToolRegistry {

    private final Map<String, AgentTool> tools;

    public ToolRegistry(List<AgentTool> registeredTools) {
        Map<String, AgentTool> registry = new LinkedHashMap<>();

        for (AgentTool tool : registeredTools) {
            Objects.requireNonNull(tool, "Tool must not be null");
            ToolDefinition definition = Objects.requireNonNull(tool.definition(), "Tool definition must not be null");
            FunctionDefinition function = Objects.requireNonNull(definition.function(), "Function definition must not be null");

            String name = function.name();
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("Tool name must not be empty");
            }

            if (registry.putIfAbsent(name, tool) != null) {
                throw new IllegalArgumentException("Duplicate tool name: " + name);
            }
        }
        this.tools = Collections.unmodifiableMap(registry);
    }

    /**
     * Возвращает описания всех зарегистрированных инструментов.
     * Эти описания отправляются LLM.
     */
    public List<ToolDefinition> getDefinitions() {
        return tools.values()
                .stream()
                .map(AgentTool::definition)
                .toList();
    }

    /**
     * Находит инструмент и передаёт ему аргументы для исполнения.
     */
    public String execute(ToolCall toolCall) {
        if (toolCall == null || toolCall.function() == null) {
            throw new IllegalArgumentException("Invalid tool call");
        }

        FunctionCall function = toolCall.function();
        String name = function.name();

        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Tool name must not be empty");
        }

        AgentTool tool = tools.get(name);

        if (tool == null) {
            throw new IllegalArgumentException("Unknown tool: " + name);
        }

        return tool.execute(function.arguments());
    }
}
