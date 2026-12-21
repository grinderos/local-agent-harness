package harness.agent.context;

import harness.model.ChatMessage;
import harness.model.ChatRequest;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContextManagerTest {

    @Test
    void shouldLeaveToolResultUnchangedWhenItFitsTheLimit() {
        ContextManager manager = new ContextManager(2_000, 256);
        String result = "short tool result";

        assertEquals(result, manager.limitToolResult(result));
    }

    @Test
    void shouldTruncateToolResultAndRetainItsBeginningAndEnding() {
        ContextManager manager = new ContextManager(2_000, 256);
        String result = "BEGIN" + "x".repeat(1_000) + "END";

        String truncated = manager.limitToolResult(result);

        assertTrue(truncated.length() <= 256);
        assertTrue(truncated.startsWith("BEGIN"));
        assertTrue(truncated.endsWith("END"));
        assertTrue(truncated.contains("Harness truncated tool output"));
        assertTrue(truncated.contains("original length=1008 chars"));
    }

    @Test
    void shouldNotSplitSurrogatePairsWhenTruncating() {
        ContextManager manager = new ContextManager(2_000, 128);
        // With a 128-char budget, the retained head and tail boundaries fall
        // between the UTF-16 halves of these two supplementary characters.
        String result = "A".repeat(25) + "🙂" + "B".repeat(192) + "🙂" + "C".repeat(24);

        String truncated = manager.limitToolResult(result);

        assertTrue(truncated.length() <= 128);
        assertFalse(endsWithUnpairedHighSurrogate(truncated));
        assertFalse(startsWithUnpairedLowSurrogate(truncated));
    }

    @Test
    void shouldRejectRequestWhenSerializedContextExceedsTheBudget() {
        ContextManager manager = new ContextManager(256, 128);
        ChatRequest request = new ChatRequest(
                "test-model",
                List.of(ChatMessage.user("x".repeat(1_000))),
                false,
                List.of()
        );

        ContextLimitExceededException exception = assertThrows(
                ContextLimitExceededException.class,
                () -> manager.validateRequest(request, "unit test")
        );

        assertEquals("unit test", exception.phase());
        assertTrue(exception.actualChars() > exception.maximumChars());
        assertEquals(256, exception.maximumChars());
        assertTrue(exception.getMessage().contains("Request context limit exceeded"));
    }

    @Test
    void shouldAcceptRequestWithinTheConfiguredBudget() throws IOException {
        ContextManager manager = new ContextManager(2_000, 256);
        ChatRequest request = new ChatRequest(
                "test-model",
                List.of(ChatMessage.user("hello")),
                false,
                List.of()
        );

        manager.validateRequest(request, "unit test");
    }

    private static boolean endsWithUnpairedHighSurrogate(String value) {
        return !value.isEmpty() && Character.isHighSurrogate(value.charAt(value.length() - 1));
    }

    private static boolean startsWithUnpairedLowSurrogate(String value) {
        return !value.isEmpty() && Character.isLowSurrogate(value.charAt(0));
    }
}
