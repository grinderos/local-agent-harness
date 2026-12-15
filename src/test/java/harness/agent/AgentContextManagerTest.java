package harness.agent;

import harness.agent.context.ContextLimitExceededException;
import harness.agent.context.ContextManager;
import harness.agent.event.AgentExecutionListener;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentContextManagerTest {

    private static final String MODEL = "test-model";

    @Test
    void shouldLimitToolResultBeforeAddingItToTheNextModelRequest() throws IOException {
        FakeChatClient client = new FakeChatClient(
                toolCallResponse(new ToolCall("call-1", new FunctionCall(0, "read_test", Map.of()))),
                finalResponse("done")
        );
        AgentTool tool = new TestTool("read_test", "BEGIN" + "x".repeat(1_000) + "END");
        Agent agent = new Agent(
                client,
                new ToolRegistry(List.of(tool)),
                MODEL,
                5,
                ToolPolicy.forMode(RunMode.AGENT),
                null,
                AgentExecutionListener.noOp(),
                new ContextManager(10_000, 256)
        );

        assertEquals("done", agent.run("Read the test resource"));

        ChatMessage toolResult = client.requests.get(1).messages().stream()
                .filter(message -> "tool".equals(message.role()))
                .findFirst()
                .orElseThrow();
        assertTrue(toolResult.content().length() <= 256);
        assertTrue(toolResult.content().startsWith("BEGIN"));
        assertTrue(toolResult.content().endsWith("END"));
        assertTrue(toolResult.content().contains("Harness truncated tool output"));
    }

    @Test
    void shouldRejectOversizedToolCallBeforeDispatchingIt() {
        FakeChatClient client = new FakeChatClient(
                toolCallResponse(new ToolCall(
                        "call-large",
                        new FunctionCall(0, "write_test", Map.of("content", "x".repeat(1_000)))
                ))
        );
        TestTool tool = new TestTool("write_test", "written");
        Agent agent = new Agent(
                client,
                new ToolRegistry(List.of(tool)),
                MODEL,
                5,
                ToolPolicy.forMode(RunMode.AGENT),
                null,
                AgentExecutionListener.noOp(),
                new ContextManager(700, 256)
        );

        assertThrows(ContextLimitExceededException.class, () -> agent.run("Write a small file"));
        assertEquals(0, tool.invocationCount);
        assertEquals(1, client.requests.size());
    }

    private static ChatResponse toolCallResponse(ToolCall toolCall) {
        return new ChatResponse(MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(toolCall)), true);
    }

    private static ChatResponse finalResponse(String content) {
        return new ChatResponse(MODEL, ChatMessage.assistant(content), true);
    }

    private static final class FakeChatClient implements ChatClient {
        private final Queue<ChatResponse> responses = new ArrayDeque<>();
        private final List<ChatRequest> requests = new ArrayList<>();

        private FakeChatClient(ChatResponse... responses) {
            this.responses.addAll(List.of(responses));
        }

        @Override
        public String model() {
            return MODEL;
        }

        @Override
        public ChatResponse chat(ChatRequest request) throws IOException {
            requests.add(request);
            ChatResponse response = responses.poll();
            if (response == null) {
                throw new IOException("Unexpected model request");
            }
            return response;
        }
    }

    private static final class TestTool implements AgentTool {
        private final String name;
        private final String result;
        private int invocationCount;

        private TestTool(String name, String result) {
            this.name = name;
            this.result = result;
        }

        @Override
        public ToolCapability capability() {
            return ToolCapability.WRITE_WORKSPACE;
        }

        @Override
        public ToolDefinition definition() {
            return new ToolDefinition("function", new FunctionDefinition(
                    name,
                    "Test tool",
                    Map.of("type", "object", "properties", Map.of(
                            "content", Map.of("type", "string")
                    ))
            ));
        }

        @Override
        public String execute(Map<String, Object> arguments) {
            invocationCount++;
            return result;
        }
    }
}
