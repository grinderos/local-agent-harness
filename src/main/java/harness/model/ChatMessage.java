package harness.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

import static com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL;

@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(NON_NULL)
public record ChatMessage(String role,
                          String content,
                          String thinking,
                          @JsonProperty("tool_name") String toolName,
                          @JsonProperty("tool_call_id") String toolCallId,
                          @JsonProperty("tool_calls") List<ToolCall> toolCalls) {

    public static ChatMessage user(String content) {
        return new ChatMessage("user", content, null, null, null, null);
    }

    public static ChatMessage assistant(String content) {
        return new ChatMessage("assistant", content, null, null, null, null);
    }

    /**
     * Старый вариант оставляем для совместимости
     * с существующим кодом.
     */
    public static ChatMessage tool(String toolName, String content) {
        return tool(toolName, null, content);
    }

    /**
     * Результат выполнения инструмента с ID исходного tool call.
     */
    public static ChatMessage tool(String toolName, String toolCallId, String content) {
        return new ChatMessage("tool", content, null, toolName, toolCallId, null);
    }
}
