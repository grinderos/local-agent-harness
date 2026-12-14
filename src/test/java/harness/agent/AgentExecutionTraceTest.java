package harness.agent;

import harness.agent.event.AgentExecutionEvent;
import harness.api.ChatClient;
import harness.config.RunMode;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.model.FunctionCall;
import harness.model.FunctionDefinition;
import harness.model.ToolCall;
import harness.model.ToolDefinition;
import harness.tools.AgentTool;
import harness.tools.ToolCapability;
import harness.tools.ToolPolicy;
import harness.tools.ToolRegistry;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentExecutionTraceTest {

    private static final String MODEL = "agent-trace-test";
    private static final String SOURCE = "class Example { }";

    @Test
    void shouldPublishCompactSummaryAndKeepFullArgumentsAndResultInStructuredEvents() throws IOException {
        ToolCall call = new ToolCall("trace-call", new FunctionCall(0, "write_file", Map.of(
                "path", "src/main/java/Example.java",
                "content", SOURCE
        )));
        FakeChatClient client = new FakeChatClient(
                toolCallResponse(call),
                finalResponse("File updated")
        );
        List<AgentExecutionEvent> events = new ArrayList<>();
        UUID sessionId = UUID.randomUUID();
        AgentTool tool = new TestWriteTool();
        Agent agent = new Agent(
                client,
                new ToolRegistry(List.of(tool)),
                MODEL,
                5,
                ToolPolicy.forMode(RunMode.AGENT),
                sessionId,
                events::add
        );

        AgentRunResult result = agent.runWithResult("Update Example.java");

        assertTrue(result.completed());
        assertEquals("File updated", result.response());
        assertEquals(2, events.size());
        AgentExecutionEvent started = events.getFirst();
        AgentExecutionEvent completed = events.getLast();
        assertEquals(AgentExecutionEvent.Type.TOOL_STARTED, started.type());
        assertEquals(AgentExecutionEvent.Type.TOOL_COMPLETED, completed.type());
        assertEquals(sessionId, completed.sessionId());
        assertTrue(completed.summary().contains("src/main/java/Example.java"));
        assertTrue(completed.summary().contains(SOURCE.length() + " chars"));
        assertFalse(completed.summary().contains(SOURCE));
        assertTrue(completed.arguments().contains(SOURCE));
        assertEquals("File saved", completed.result());
        assertTrue(completed.successful());
    }

    private static ChatResponse toolCallResponse(ToolCall call) {
        return new ChatResponse(MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(call)), true);
    }

    private static ChatResponse finalResponse(String content) {
        return new ChatResponse(MODEL, ChatMessage.assistant(content), true);
    }

    private static final class FakeChatClient implements ChatClient {
        private final Queue<ChatResponse> responses = new ArrayDeque<>();

        private FakeChatClient(ChatResponse... responses) {
            this.responses.addAll(List.of(responses));
        }

        @Override
        public String model() {
            return MODEL;
        }

        @Override
        public ChatResponse chat(ChatRequest request) throws IOException {
            ChatResponse response = responses.poll();
            if (response == null) {
                throw new IOException("No fake model response configured");
            }
            return response;
        }
    }

    private static final class TestWriteTool implements AgentTool {
        @Override
        public ToolCapability capability() {
            return ToolCapability.WRITE_WORKSPACE;
        }

        @Override
        public ToolDefinition definition() {
            return new ToolDefinition("function", new FunctionDefinition(
                    "write_file", "Write a test file", Map.of("type", "object", "properties", Map.of())
            ));
        }

        @Override
        public String execute(Map<String, Object> arguments) {
            return "File saved";
        }
    }
}
