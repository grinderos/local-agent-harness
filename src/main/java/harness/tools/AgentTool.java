package harness.tools;

import harness.model.ToolDefinition;

import java.util.Map;

/**
 * Контракт инструмента
 */
public interface AgentTool {

    /**
     * Возвращает описание инструмента для LLM.
     */
    ToolDefinition definition();

    /**
     * Выполняет инструмент с переданными аргументами.
     */
    String execute(Map<String, Object> arguments);
}