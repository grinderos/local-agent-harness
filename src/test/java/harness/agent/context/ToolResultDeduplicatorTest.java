package harness.agent.context;

import harness.model.ChatMessage;
import harness.model.FunctionCall;
import harness.model.ToolCall;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ToolResultDeduplicatorTest {

    private static final String FILE_CONTENT = "package demo;\nclass File {}";

    @Test
    void shouldReturnReferenceForIdenticalResultFromSameToolAndArguments() {
        ToolResultDeduplicator deduplicator = new ToolResultDeduplicator();
        List<ChatMessage> history = history("call-1", "read_file", Map.of("path", "src/File.java"), FILE_CONTENT);

        String result = deduplicator.deduplicate(
                call("call-2", "read_file", Map.of("path", "src/File.java")),
                FILE_CONTENT,
                history,
                true
        );

        assertFalse(result.contains(FILE_CONTENT));
        assertTrue(result.contains("call-1"));
        assertEquals("call-1", ToolResultDeduplicator.referencedToolCallId(result));
    }

    @Test
    void shouldReturnFullResultWhenContentChanged() {
        ToolResultDeduplicator deduplicator = new ToolResultDeduplicator();
        List<ChatMessage> history = history("call-1", "read_file", Map.of("path", "src/File.java"), FILE_CONTENT);
        String changed = FILE_CONTENT + "\n// changed";

        String result = deduplicator.deduplicate(
                call("call-2", "read_file", Map.of("path", "src/File.java")),
                changed,
                history,
                true
        );

        assertEquals(changed, result);
    }

    @Test
    void shouldNotUseTheCurrentToolCallAsItsOwnPreviousResult() {
        ToolResultDeduplicator deduplicator = new ToolResultDeduplicator();
        List<ChatMessage> history = history("call-1", "read_file", Map.of("path", "src/File.java"), FILE_CONTENT);

        String result = deduplicator.deduplicate(
                call("call-1", "read_file", Map.of("path", "src/File.java")),
                FILE_CONTENT,
                history,
                true
        );

        assertEquals(FILE_CONTENT, result);
    }

    @Test
    void shouldNotDeduplicateSameContentForDifferentArguments() {
        ToolResultDeduplicator deduplicator = new ToolResultDeduplicator();
        List<ChatMessage> history = history("call-1", "read_file", Map.of("path", "src/First.java"), FILE_CONTENT);

        String result = deduplicator.deduplicate(
                call("call-2", "read_file", Map.of("path", "src/Second.java")),
                FILE_CONTENT,
                history,
                true
        );

        assertEquals(FILE_CONTENT, result);
    }

    @Test
    void shouldNotDeduplicateWhenToolIsNotEligible() {
        ToolResultDeduplicator deduplicator = new ToolResultDeduplicator();
        List<ChatMessage> history = history("call-1", "write_file", Map.of("path", "src/File.java"), "written");

        String result = deduplicator.deduplicate(
                call("call-2", "write_file", Map.of("path", "src/File.java")),
                "written",
                history,
                false
        );

        assertEquals("written", result);
    }

    @Test
    void shouldNotUsePriorToolFailureAsReferenceSource() {
        ToolResultDeduplicator deduplicator = new ToolResultDeduplicator();
        List<ChatMessage> history = history("call-1", "read_file", Map.of("path", "src/File.java"),
                "Tool execution failed: Access denied");

        String result = deduplicator.deduplicate(
                call("call-2", "read_file", Map.of("path", "src/File.java")),
                "Tool execution failed: Access denied",
                history,
                true
        );

        assertEquals("Tool execution failed: Access denied", result);
    }

    @Test
    void shouldNotUseTruncatedPriorResultAsReferenceSource() {
        ToolResultDeduplicator deduplicator = new ToolResultDeduplicator();
        String truncated = "start\n[Harness truncated tool output: original length=5000 chars; limit=2000 chars]\nend";
        List<ChatMessage> history = history("call-1", "read_file", Map.of("path", "src/File.java"), truncated);

        String result = deduplicator.deduplicate(
                call("call-2", "read_file", Map.of("path", "src/File.java")),
                "complete raw content",
                history,
                true
        );

        assertEquals("complete raw content", result);
    }

    @Test
    void shouldRestoreReferenceWhenCompactionRemovedItsSourceResult() {
        ToolResultDeduplicator deduplicator = new ToolResultDeduplicator();
        List<ChatMessage> history = history("call-1", "read_file", Map.of("path", "src/File.java"), FILE_CONTENT);
        String reference = deduplicator.deduplicate(
                call("call-2", "read_file", Map.of("path", "src/File.java")),
                FILE_CONTENT,
                history,
                true
        );
        List<ChatMessage> compacted = List.of(
                ChatMessage.user("Task"),
                ChatMessage.tool("read_file", "call-2", reference)
        );

        List<ChatMessage> restored = deduplicator.restoreDanglingReferences(compacted);

        assertEquals(FILE_CONTENT, restored.getLast().content());
        assertNotEquals(reference, restored.getLast().content());
    }

    @Test
    void shouldKeepReferenceWhenSourceResultRemainsInContext() {
        ToolResultDeduplicator deduplicator = new ToolResultDeduplicator();
        List<ChatMessage> history = history("call-1", "read_file", Map.of("path", "src/File.java"), FILE_CONTENT);
        String reference = deduplicator.deduplicate(
                call("call-2", "read_file", Map.of("path", "src/File.java")),
                FILE_CONTENT,
                history,
                true
        );
        List<ChatMessage> messages = List.of(
                history.get(0), history.get(1),
                ChatMessage.tool("read_file", "call-2", reference)
        );

        List<ChatMessage> result = deduplicator.restoreDanglingReferences(messages);

        assertEquals(reference, result.getLast().content());
    }

    @Test
    void shouldNotDeduplicateWhenEarlierToolResultIsNoLongerInTheCurrentContext() {
        ToolResultDeduplicator deduplicator = new ToolResultDeduplicator();
        String result = deduplicator.deduplicate(
                call("call-2", "read_file", Map.of("path", "src/File.java")),
                FILE_CONTENT,
                List.of(ChatMessage.user("Older result was compacted away")),
                true
        );

        assertEquals(FILE_CONTENT, result);
    }

    @Test
    void shouldNotDeduplicateDifferentToolNamesWithSameArgumentsAndContent() {
        ToolResultDeduplicator deduplicator = new ToolResultDeduplicator();
        List<ChatMessage> history = history("call-1", "search_files", Map.of("path", "src"), FILE_CONTENT);

        String result = deduplicator.deduplicate(
                call("call-2", "search_in_files", Map.of("path", "src")),
                FILE_CONTENT,
                history,
                true
        );

        assertEquals(FILE_CONTENT, result);
    }

    private static List<ChatMessage> history(String id, String toolName, Map<String, Object> arguments, String result) {
        return List.of(
                new ChatMessage("assistant", null, null, null, null,
                        List.of(call(id, toolName, arguments))),
                ChatMessage.tool(toolName, id, result)
        );
    }

    private static ToolCall call(String id, String name, Map<String, Object> arguments) {
        return new ToolCall(id, new FunctionCall(0, name, arguments));
    }
}
