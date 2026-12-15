package harness.agent.context;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import harness.config.AppConfig;
import harness.model.ChatRequest;

import java.io.IOException;
import java.util.Objects;

/**
 * Applies conservative character-based limits to model requests and tool results.
 * Character counts are an approximation of tokenizer usage and are deliberately
 * provider-independent. The request size includes message history and tool schemas.
 */
public final class ContextManager {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String TOOL_TRUNCATION_MARKER =
            "\n[Harness truncated tool output: original length=%d chars; limit=%d chars]\n";
    private static final String TRACE_TRUNCATION_MARKER =
            "\n[Harness truncated diagnostic data: original length=%d chars; limit=%d chars]\n";

    private final int maxRequestContextChars;
    private final int maxToolResultChars;

    public ContextManager(int maxRequestContextChars, int maxToolResultChars) {
        if (maxRequestContextChars <= 0) {
            throw new IllegalArgumentException("Maximum request context size must be greater than zero");
        }
        if (maxToolResultChars <= 0 || maxToolResultChars > maxRequestContextChars) {
            throw new IllegalArgumentException(
                    "Maximum tool result size must be positive and no greater than the request context size"
            );
        }
        this.maxRequestContextChars = maxRequestContextChars;
        this.maxToolResultChars = maxToolResultChars;
    }

    public static ContextManager defaults() {
        return new ContextManager(
                AppConfig.DEFAULT_MAX_REQUEST_CONTEXT_CHARS,
                AppConfig.DEFAULT_MAX_TOOL_RESULT_CHARS
        );
    }

    /**
     * Checks the complete logical request before it is sent to the provider.
     * Serialization accounts for message history, tool calls, arguments and tool definitions.
     */
    public void validateRequest(ChatRequest request, String phase) throws IOException {
        Objects.requireNonNull(request, "Chat request must not be null");
        if (phase == null || phase.isBlank()) {
            throw new IllegalArgumentException("Context validation phase must not be empty");
        }

        int actualChars = serializedSize(request);
        if (actualChars > maxRequestContextChars) {
            throw new ContextLimitExceededException(phase, actualChars, maxRequestContextChars);
        }
    }

    /** Limits one tool result while retaining its beginning and ending for useful diagnostics. */
    public String limitToolResult(String result) {
        return truncate(result, maxToolResultChars, TOOL_TRUNCATION_MARKER);
    }

    /** Limits diagnostic arguments before they are retained in transient execution events. */
    public String limitDiagnosticText(String value) {
        return truncate(value, maxToolResultChars, TRACE_TRUNCATION_MARKER);
    }

    public int maxRequestContextChars() {
        return maxRequestContextChars;
    }

    public int maxToolResultChars() {
        return maxToolResultChars;
    }

    private int serializedSize(ChatRequest request) throws IOException {
        try {
            return OBJECT_MAPPER.writeValueAsString(request).length();
        } catch (JsonProcessingException exception) {
            throw new IOException("Cannot estimate serialized request context size", exception);
        }
    }

    private String truncate(String value, int maximumChars, String markerTemplate) {
        if (value == null || value.length() <= maximumChars) {
            return value == null ? "" : value;
        }

        String marker = markerTemplate.formatted(value.length(), maximumChars);
        int contentChars = maximumChars - marker.length();
        if (contentChars <= 0) {
            // Configured limits are validated as positive; retain a bounded marker for unusually small limits.
            return marker.substring(0, maximumChars);
        }

        int headChars = (contentChars + 1) / 2;
        int tailChars = contentChars - headChars;
        int headEnd = avoidSplittingSurrogatePair(value, headChars, false);
        int tailStart = avoidSplittingSurrogatePair(value, value.length() - tailChars, true);

        return value.substring(0, headEnd) + marker + value.substring(tailStart);
    }

    private int avoidSplittingSurrogatePair(String value, int index, boolean moveForward) {
        if (index <= 0 || index >= value.length()) {
            return index;
        }
        if (Character.isHighSurrogate(value.charAt(index - 1))
                && Character.isLowSurrogate(value.charAt(index))) {
            return moveForward ? index + 1 : index - 1;
        }
        return index;
    }
}
