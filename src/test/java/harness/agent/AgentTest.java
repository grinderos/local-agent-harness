package harness.agent;

import harness.api.ChatClient;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.model.FunctionCall;
import harness.model.FunctionDefinition;
import harness.model.ToolCall;
import harness.model.ToolDefinition;
import harness.tools.AgentTool;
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

class AgentTest {

    private static final String MODEL = "test-model";

    @Test
    void shouldExecuteToolAndSendResultWithOriginalToolCallId() throws IOException {
        // Arrange
        ToolCall toolCall = toolCall("call-123", "echo", Map.of("value", "hello"));

        FakeChatClient client = new FakeChatClient(
                toolCallResponse(toolCall),
                finalResponse("Task completed")
        );

        TestTool tool = new TestTool("echo", "processed:hello");

        ToolRegistry toolRegistry = new ToolRegistry(List.of(tool));

        Agent agent = new Agent(client, toolRegistry, MODEL, 5);

        // Act
        String result = agent.run("Call echo tool");

        // Assert
        assertEquals("Task completed", result);

        assertEquals(1, tool.invocationCount);
        assertEquals(Map.of("value", "hello"), tool.receivedArguments);

        assertEquals(2, client.requests.size());

        ChatRequest secondRequest = client.requests.get(1);

        // user -> assistant(tool_call) -> tool(result)
        assertEquals(3, secondRequest.messages().size());

        ChatMessage assistantMessage = secondRequest.messages().get(1);

        assertEquals("assistant", assistantMessage.role());
        assertEquals("call-123", assistantMessage.toolCalls().get(0).id());

        ChatMessage toolResult = secondRequest.messages().get(2);

        assertEquals("tool", toolResult.role());
        assertEquals("echo", toolResult.toolName());
        assertEquals("call-123", toolResult.toolCallId());
        assertEquals("processed:hello", toolResult.content());

        assertEquals("echo", secondRequest.tools().get(0).function().name());
    }

    @Test
    void shouldExecuteMultipleToolsInOneIteration() throws IOException {
        // Arrange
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

        // Act
        String result = agent.run("Execute both tools");

        // Assert
        assertEquals("Both tools completed", result);

        assertEquals(1, firstTool.invocationCount);
        assertEquals(1, secondTool.invocationCount);

        assertEquals(2, client.requests.size());

        ChatRequest secondRequest = client.requests.get(1);

        // user -> assistant(two tool calls) -> tool -> tool
        assertEquals(4, secondRequest.messages().size());

        ChatMessage firstResult = secondRequest.messages().get(2);
        ChatMessage secondResult = secondRequest.messages().get(3);

        assertEquals("tool", firstResult.role());
        assertEquals("call-1", firstResult.toolCallId());
        assertEquals("first", firstResult.toolName());
        assertEquals("result-one", firstResult.content());

        assertEquals("tool", secondResult.role());
        assertEquals("call-2", secondResult.toolCallId());
        assertEquals("second", secondResult.toolName());
        assertEquals("result-two", secondResult.content());
    }

    @Test
    void shouldReturnToolExecutionErrorToModel() throws IOException {
        // Arrange
        ToolCall toolCall = toolCall("call-error", "unstable", Map.of());

        FakeChatClient client = new FakeChatClient(
                toolCallResponse(toolCall),
                finalResponse("I handled the error")
        );

        TestTool tool = new TestTool("unstable", null, new IllegalStateException("Simulated failure"));
        Agent agent = new Agent(client, new ToolRegistry(List.of(tool)), MODEL, 5);

        // Act
        String result = agent.run("Execute unstable tool");

        // Assert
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
        // Arrange
        ToolCall toolCall = toolCall("call-unknown", "missing_tool", Map.of());

        FakeChatClient client = new FakeChatClient(
                toolCallResponse(toolCall),
                finalResponse("I will use an available tool")
        );

        Agent agent = new Agent(client, new ToolRegistry(List.of()), MODEL, 5);

        // Act
        String result = agent.run("Call missing tool");

        // Assert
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
        // Arrange
        ToolCall toolCall = toolCall("call-last", "echo", Map.of());

        FakeChatClient client = new FakeChatClient(toolCallResponse(toolCall));
        TestTool tool = new TestTool("echo", "result");
        Agent agent = new Agent(client, new ToolRegistry(List.of(tool)), MODEL, 1);

        // Act
        String result = agent.run("Execute echo");

        // Assert
        assertEquals("Agent stopped: maximum number of iterations reached before executing the requested tools.", result);

        // На последней итерации Agent не должен выполнять инструменты:
        // результаты некому будет отправить обратно модели.
        assertEquals(0, tool.invocationCount);
        assertEquals(1, client.requests.size());
    }

    @Test
    void shouldFailFastWhenToolCallIsMalformed() throws IOException {
        // Arrange
        ToolCall malformedCall = new ToolCall("call-broken", null);

        FakeChatClient client = new FakeChatClient(toolCallResponse(malformedCall));

        Agent agent = new Agent(client, new ToolRegistry(List.of()), MODEL, 5);

        // Act & Assert
        assertThrows(IllegalArgumentException.class, () -> agent.run("Execute malformed tool call"));
        assertEquals(1, client.requests.size());
    }

    private static ToolCall toolCall(String id, String name, Map<String, Object> arguments) {
        return new ToolCall(id, new FunctionCall(0, name, arguments));
    }

    private static ChatResponse toolCallResponse(ToolCall... toolCalls) {
        return new ChatResponse(
                MODEL,
                new ChatMessage(
                        "assistant",
                        null,
                        null,
                        null,
                        null,
                        List.of(toolCalls)
                ),
                true
        );
    }

    private static ChatResponse finalResponse(String content) {
        return new ChatResponse(MODEL, ChatMessage.assistant(content), true);
    }

    /**
     * Тестовый LLM-клиент.
     * Возвращает подготовленные ответы и сохраняет отправленные запросы.
     */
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

    /**
     * Тестовый инструмент с возможностью имитации ошибки.
     */
    private static class TestTool implements AgentTool {

        private final String name;
        private final String result;
        private final RuntimeException exception;

        private int invocationCount;
        private Map<String, Object> receivedArguments;

        private TestTool(String name, String result) {
            this(name, result, null);
        }

        private TestTool(String name, String result, RuntimeException exception) {
            this.name = name;
            this.result = result;
            this.exception = exception;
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
