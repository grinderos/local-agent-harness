package harness.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

import static com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL;

@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(NON_NULL)
public record ChatMessage(
        String role,
        String content,
        String thinking,

        @JsonProperty("tool_name")
        String toolName,

        @JsonProperty("tool_calls")
        List<ToolCall> toolCalls
) {

    public static ChatMessage user(String content) {
        return new ChatMessage(
                "user",
                content,
                null,
                null,
                null
        );
    }

    public static ChatMessage assistant(String content) {
        return new ChatMessage(
                "assistant",
                content,
                null,
                null,
                null
        );
    }

    public static ChatMessage tool(String toolName, String content) {
        return new ChatMessage(
                "tool",
                content,
                null,
                toolName,
                null
        );
    }
}