package harness.agent;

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

class AgentTest {

    private static final String MODEL = "test-model";

    @Test
    void shouldExecuteToolAndSendResultWithOriginalToolCallId() throws IOException {
        ToolCall toolCall = toolCall("call-123", "echo", Map.of("value", "hello"));
        FakeChatClient client = new FakeChatClient(
                toolCallResponse(toolCall),
                finalResponse("Task completed")
        );
        TestTool tool = new TestTool("echo", "processed:hello");
        ToolRegistry toolRegistry = new ToolRegistry(List.of(tool));
        Agent agent = new Agent(client, toolRegistry, MODEL, 5);

        String result = agent.run("Call echo tool");

        assertEquals("Task completed", result);
        assertEquals(1, tool.invocationCount);
        assertEquals(Map.of("value", "hello"), tool.receivedArguments);
        assertEquals(2, client.requests.size());

        ChatRequest secondRequest = client.requests.get(1);
        assertEquals(3, secondRequest.messages().size());

        ChatMessage assistantMessage = secondRequest.messages().get(1);
        assertEquals("assistant", assistantMessage.role());
        assertEquals("call-123", assistantMessage.toolCalls().getFirst().id());

        ChatMessage toolResult = secondRequest.messages().get(2);
        assertEquals("tool", toolResult.role());
        assertEquals("echo", toolResult.toolName());
        assertEquals("call-123", toolResult.toolCallId());
        assertEquals("processed:hello", toolResult.content());
        assertEquals("echo", secondRequest.tools().getFirst().function().name());
    }

    @Test
    void shouldExecuteMultipleToolsInOneIteration() throws IOException {
        ToolCall firstCall = toolCall("call-1", "first", Map.of("value", "one"));
        ToolCall secondCall = toolCall("call-2", "second", Map.of("value", "two"));
        FakeChatClient client = new FakeChatClient(
                toolCallResponse(firstCall, secondCall),
                finalResponse("Both tools completed")
        );
        TestTool firstTool = new TestTool("first", "result-one");
        TestTool secondTool = new TestTool("second", "result-two");
        ToolRegistry toolRegistry = new ToolRegistry(List.of(firstTool, secondTool));
        Agent agent = new Agent(client, toolRegistry, MODEL, 5);

        String result = agent.run("Execute both tools");

        assertEquals("Both tools completed", result);
        assertEquals(1, firstTool.invocationCount);
        assertEquals(1, secondTool.invocationCount);
        assertEquals(2, client.requests.size());

        ChatRequest secondRequest = client.requests.get(1);
        assertEquals(4, secondRequest.messages().size());

        ChatMessage firstResult = secondRequest.messages().get(2);
        assertEquals("tool", firstResult.role());
        assertEquals("call-1", firstResult.toolCallId());
        assertEquals("first", firstResult.toolName());
        assertEquals("result-one", firstResult.content());

        ChatMessage secondResult = secondRequest.messages().get(3);
        assertEquals("tool", secondResult.role());
        assertEquals("call-2", secondResult.toolCallId());
        assertEquals("second", secondResult.toolName());
        assertEquals("result-two", secondResult.content());
    }

    @Test
    void shouldReturnToolExecutionErrorToModel() throws IOException {
        ToolCall toolCall = toolCall("call-error", "unstable", Map.of());
        FakeChatClient client = new FakeChatClient(
                toolCallResponse(toolCall),
                finalResponse("I handled the error")
        );
        TestTool tool = new TestTool("unstable", null, new IllegalStateException("Simulated failure"));
        Agent agent = new Agent(client, new ToolRegistry(List.of(tool)), MODEL, 5);

        String result = agent.run("Execute unstable tool");

        assertEquals("I handled the error", result);
        assertEquals(1, tool.invocationCount);

        ChatRequest secondRequest = client.requests.get(1);
        ChatMessage toolResult = secondRequest.messages().get(2);
        assertEquals("tool", toolResult.role());
        assertEquals("call-error", toolResult.toolCallId());
        assertEquals("Tool execution failed: Simulated failure", toolResult.content());
    }

    @Test
    void shouldReturnUnknownToolErrorToModel() throws IOException {
        ToolCall toolCall = toolCall("call-unknown", "missing_tool", Map.of());
        FakeChatClient client = new FakeChatClient(
                toolCallResponse(toolCall),
                finalResponse("I will use an available tool")
        );
        Agent agent = new Agent(client, new ToolRegistry(List.of()), MODEL, 5);

        String result = agent.run("Call missing tool");

        assertEquals("I will use an available tool", result);
        assertEquals(2, client.requests.size());

        ChatRequest secondRequest = client.requests.get(1);
        ChatMessage toolResult = secondRequest.messages().get(2);
        assertEquals("tool", toolResult.role());
        assertEquals("call-unknown", toolResult.toolCallId());
        assertEquals("Tool execution failed: Unknown tool: missing_tool", toolResult.content());
    }

    @Test
    void shouldStopBeforeExecutingToolsWhenMaxIterationsReached() throws IOException {
        ToolCall toolCall = toolCall("call-last", "echo", Map.of());
        FakeChatClient client = new FakeChatClient(toolCallResponse(toolCall));
        TestTool tool = new TestTool("echo", "result");
        Agent agent = new Agent(client, new ToolRegistry(List.of(tool)), MODEL, 1);

        String result = agent.run("Execute echo");

        assertEquals(
                "Agent stopped: maximum number of iterations reached before executing the requested tools.",
                result
        );
        assertEquals(0, tool.invocationCount);
        assertEquals(1, client.requests.size());
    }

    @Test
    void shouldEnforcePlanPolicyEvenWhenModelRequestsWriteToolDirectly() throws IOException {
        ToolCall writeCall = toolCall("call-write", "write_file", Map.of());
        FakeChatClient client = new FakeChatClient(
                toolCallResponse(writeCall),
                finalResponse("The write was blocked")
        );
        TestTool readTool = new TestTool("read_file", "read", ToolCapability.READ_WORKSPACE);
        TestTool writeTool = new TestTool("write_file", "written", ToolCapability.WRITE_WORKSPACE);
        ToolRegistry registry = new ToolRegistry(List.of(readTool, writeTool));
        Agent agent = new Agent(client, registry, MODEL, 5, ToolPolicy.forMode(RunMode.PLAN));

        String result = agent.run("Inspect but do not modify the project");

        assertEquals("The write was blocked", result);
        assertEquals(0, writeTool.invocationCount);
        assertEquals(List.of("read_file"), client.requests.getFirst().tools().stream()
                .map(definition -> definition.function().name())
                .toList());
        assertTrue(client.requests.get(1).messages().get(2).content().contains("not allowed in mode PLAN"));
    }

    @Test
    void shouldFailFastWhenToolCallIsMalformed() {
        ToolCall malformedCall = new ToolCall("call-broken", null);
        FakeChatClient client = new FakeChatClient(toolCallResponse(malformedCall));
        Agent agent = new Agent(client, new ToolRegistry(List.of()), MODEL, 5);

        assertThrows(IllegalArgumentException.class, () -> agent.run("Execute malformed tool call"));
        assertEquals(1, client.requests.size());
    }

    private static ToolCall toolCall(String id, String name, Map<String, Object> arguments) {
        return new ToolCall(id, new FunctionCall(0, name, arguments));
    }

    private static ChatResponse toolCallResponse(ToolCall... toolCalls) {
        return new ChatResponse(
                MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(toolCalls)),
                true
        );
    }

    private static ChatResponse finalResponse(String content) {
        return new ChatResponse(MODEL, ChatMessage.assistant(content), true);
    }

    private static class FakeChatClient implements ChatClient {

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
            requests.add(new ChatRequest(
                    request.model(),
                    List.copyOf(request.messages()),
                    request.stream(),
                    List.copyOf(request.tools())
            ));

            ChatResponse response = responses.poll();
            if (response == null) {
                throw new IOException("Unexpected request to FakeChatClient");
            }
            return response;
        }
    }

    private static class TestTool implements AgentTool {

        private final String name;
        private final String result;
        private final RuntimeException exception;
        private final ToolCapability capability;

        private int invocationCount;
        private Map<String, Object> receivedArguments;

        private TestTool(String name, String result) {
            this(name, result, null, ToolCapability.READ_WORKSPACE);
        }

        private TestTool(String name, String result, RuntimeException exception) {
            this(name, result, exception, ToolCapability.READ_WORKSPACE);
        }

        private TestTool(String name, String result, ToolCapability capability) {
            this(name, result, null, capability);
        }

        private TestTool(String name, String result, RuntimeException exception, ToolCapability capability) {
            this.name = name;
            this.result = result;
            this.exception = exception;
            this.capability = capability;
        }

        @Override
        public ToolCapability capability() {
            return capability;
        }

        @Override
        public ToolDefinition definition() {
            return new ToolDefinition(
                    "function",
                    new FunctionDefinition(
                            name,
                            "Test tool: " + name,
                            Map.of(
                                    "type", "object",
                                    "properties", Map.of()
                            )
                    )
            );
        }

        @Override
        public String execute(Map<String, Object> arguments) {
            invocationCount++;
            receivedArguments = arguments == null ? null : Map.copyOf(arguments);

            if (exception != null) {
                throw exception;
            }
            return result;
        }
    }
}
