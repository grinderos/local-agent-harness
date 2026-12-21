package harness.agent.context;

import harness.api.ChatClient;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SessionTranscriptCompactorTest {

    private static final String MODEL = "session-history-test-model";

    @Test
    void shouldSummarizeOldTranscriptAndPreserveNewestMessagesVerbatim() throws IOException {
        ConversationCompactor compactor = new ConversationCompactor(new ContextManager(3_000, 1_500));
        RecordingChatClient client = new RecordingChatClient();
        List<ChatMessage> history = new ArrayList<>();
        history.add(ChatMessage.user("EARLY USER DECISION " + "u".repeat(1_100)));
        history.add(ChatMessage.assistant("EARLY TASK OUTCOME " + "a".repeat(1_100)));
        history.add(ChatMessage.user("Recent question " + "r".repeat(600)));
        history.add(ChatMessage.assistant("Recent answer " + "s".repeat(600)));
        history.add(ChatMessage.user("LATEST USER REQUEST"));
        history.add(ChatMessage.assistant("LATEST ASSISTANT RESPONSE"));

        List<ChatMessage> compacted = compactor.compactSessionTranscript(history, client, MODEL, 1_200);

        assertTrue(compacted.size() < history.size());
        assertTrue(compacted.getFirst().content().contains("Harness historical context summary"));
        assertEquals(history.get(4), compacted.get(compacted.size() - 2));
        assertEquals(history.get(5), compacted.getLast());
        String allSummarizerInputs = client.requests.stream()
                .map(request -> request.messages().get(1).content())
                .collect(java.util.stream.Collectors.joining("\n"));
        assertTrue(allSummarizerInputs.contains("EARLY USER DECISION"));
        assertTrue(allSummarizerInputs.contains("EARLY TASK OUTCOME"));
        assertTrue(client.requests.stream().allMatch(request -> request.tools().isEmpty()));
    }

    @Test
    void shouldFailWithoutDroppingHistoryWhenNewestMessageAloneExceedsBudget() {
        ConversationCompactor compactor = new ConversationCompactor(new ContextManager(2_000, 1_000));
        RecordingChatClient client = new RecordingChatClient();
        List<ChatMessage> history = List.of(
                ChatMessage.user("Older message"),
                ChatMessage.user("LATEST " + "x".repeat(2_000))
        );

        org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                () -> compactor.compactSessionTranscript(history, client, MODEL, 300));
        assertFalse(client.requests.isEmpty(), "Older messages may be summarized, but the oversized newest message is never dropped");
    }

    private static final class RecordingChatClient implements ChatClient {
        private final List<ChatRequest> requests = new ArrayList<>();

        @Override
        public String model() {
            return MODEL;
        }

        @Override
        public ChatResponse chat(ChatRequest request) {
            requests.add(request);
            return new ChatResponse(MODEL,
                    ChatMessage.assistant("Summary preserves earlier user decisions and task outcomes."), true);
        }
    }
}
