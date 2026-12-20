package harness.agent.context;

import harness.model.ChatMessage;
import harness.model.FunctionCall;
import harness.model.ToolCall;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Replaces an identical repeated read-only tool result with a reference to the earlier
 * result already present in the current Agent conversation.
 *
 * <p>This class deliberately does not cache workspace state. Every tool invocation is still
 * executed; only the response sent back to the model may be shortened.</p>
 */
public final class ToolResultDeduplicator {

    private static final String REFERENCE_PREFIX = "[HARNESS_TOOL_RESULT_REFERENCE:";
    private static final String TRUNCATION_MARKER = "[Harness truncated tool output:";
    private static final String TOOL_FAILURE_PREFIX = "Tool execution failed:";

    /** Keeps original visible results so references can be restored if history compaction removes their source. */
    private final Map<String, String> referencedResults = new HashMap<>();

    /**
     * Returns a short reference only when a previous successful result for the same tool and
     * exact arguments is still present in the supplied conversation and is byte-for-byte equal
     * to the new raw result.
     */
    public String deduplicate(
            ToolCall currentCall,
            String rawResult,
            List<ChatMessage> messages,
            boolean supported
    ) {
        Objects.requireNonNull(messages, "Conversation messages must not be null");
        if (!supported || currentCall == null || currentCall.function() == null
                || currentCall.id() == null || currentCall.id().isBlank()
                || rawResult == null || rawResult.isEmpty()) {
            return rawResult;
        }

        FunctionCall currentFunction = currentCall.function();
        String currentName = currentFunction.name();
        if (currentName == null || currentName.isBlank()) {
            return rawResult;
        }
        Map<String, Object> currentArguments = argumentsOf(currentFunction);

        Map<String, ToolCall> callsById = new HashMap<>();
        PreviousResult match = null;
        for (ChatMessage message : messages) {
            if (message == null) {
                continue;
            }
            if ("assistant".equals(message.role()) && message.toolCalls() != null) {
                for (ToolCall call : message.toolCalls()) {
                    if (call != null && call.id() != null && call.function() != null) {
                        callsById.put(call.id(), call);
                    }
                }
            } else if ("tool".equals(message.role())
                    && message.toolCallId() != null
                    && !currentCall.id().equals(message.toolCallId())
                    && message.toolName() != null
                    && message.content() != null) {
                ToolCall previousCall = callsById.get(message.toolCallId());
                if (previousCall == null || previousCall.function() == null
                        || !currentName.equals(message.toolName())
                        || !currentName.equals(previousCall.function().name())
                        || !Objects.equals(currentArguments, argumentsOf(previousCall.function()))
                        || isReference(message.content())
                        || isTruncated(message.content())
                        || isFailureResult(message.content())) {
                    continue;
                }
                // The latest matching full result wins. A reference is never used as a source.
                match = new PreviousResult(message.toolCallId(), message.content());
            }
        }

        if (match == null || !rawResult.equals(match.content())) {
            return rawResult;
        }

        referencedResults.put(match.toolCallId(), match.content());
        return referenceResult(match.toolCallId());
    }

    /**
     * Restores any reference whose source tool result was removed by conversation compaction.
     * This keeps the model from receiving a dangling pointer. The caller should compact again
     * after restoration so the restored content is still subject to the normal context budget.
     */
    public List<ChatMessage> restoreDanglingReferences(List<ChatMessage> messages) {
        Objects.requireNonNull(messages, "Conversation messages must not be null");
        Set<String> availableFullResults = new HashSet<>();
        for (ChatMessage message : messages) {
            if (message != null && "tool".equals(message.role())
                    && message.toolCallId() != null
                    && message.content() != null
                    && !isReference(message.content())
                    && !isTruncated(message.content())) {
                availableFullResults.add(message.toolCallId());
            }
        }

        List<ChatMessage> restored = null;
        for (int i = 0; i < messages.size(); i++) {
            ChatMessage message = messages.get(i);
            if (message == null || !"tool".equals(message.role()) || message.content() == null) {
                continue;
            }
            String sourceCallId = referencedToolCallId(message.content());
            if (sourceCallId == null || availableFullResults.contains(sourceCallId)) {
                continue;
            }
            String originalContent = referencedResults.get(sourceCallId);
            if (originalContent == null) {
                // Defensive fallback: leave the marker intact rather than inventing content.
                continue;
            }
            if (restored == null) {
                restored = new ArrayList<>(messages);
            }
            restored.set(i, ChatMessage.tool(message.toolName(), message.toolCallId(), originalContent));
        }
        return restored == null ? messages : List.copyOf(restored);
    }

    /** Returns the source tool-call id encoded in a reference result, or null for ordinary content. */
    public static String referencedToolCallId(String content) {
        if (content == null || !content.startsWith(REFERENCE_PREFIX)) {
            return null;
        }
        int end = content.indexOf(']', REFERENCE_PREFIX.length());
        if (end < 0 || end == REFERENCE_PREFIX.length()) {
            return null;
        }
        return content.substring(REFERENCE_PREFIX.length(), end);
    }

    private static String referenceResult(String sourceCallId) {
        return REFERENCE_PREFIX + sourceCallId + "]\n"
                + "The result of this tool call is identical to the complete result of the earlier tool call "
                + sourceCallId + ". Reuse that earlier tool result as the result for this call. "
                + "No file or search content is repeated here.";
    }

    private static boolean isReference(String content) {
        return referencedToolCallId(content) != null;
    }

    private static boolean isTruncated(String content) {
        return content.contains(TRUNCATION_MARKER);
    }

    private static boolean isFailureResult(String content) {
        return content.startsWith(TOOL_FAILURE_PREFIX);
    }

    private static Map<String, Object> argumentsOf(FunctionCall function) {
        return function.arguments() == null ? Map.of() : function.arguments();
    }

    private record PreviousResult(String toolCallId, String content) {
    }
}
