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

class AgentTest {

    private static final String MODEL = "test-model";
    private static final String TOOL_CALL_ID = "call-123";

    @Test
    void shouldExecuteToolAndSendResultWithOriginalToolCallId() throws IOException {
        // Arrange

        ToolCall toolCall = new ToolCall(
                TOOL_CALL_ID,
                new FunctionCall(
                        0,
                        "echo",
                        Map.of("value", "hello")
                )
        );

        FakeChatClient client = new FakeChatClient(
                new ChatResponse(
                        MODEL,
                        new ChatMessage(
                                "assistant",
                                null,
                                null,
                                null,
                                null,
                                List.of(toolCall)
                        ),
                        true
                ),
                new ChatResponse(
                        MODEL,
                        ChatMessage.assistant("Task completed"),
                        true
                )
        );

        RecordingTool tool = new RecordingTool();

        ToolRegistry toolRegistry = new ToolRegistry(List.of(tool));

        Agent agent = new Agent(
                client,
                toolRegistry,
                MODEL,
                5
        );

        // Act

        String result = agent.run("Call echo tool");

        // Assert

        assertEquals("Task completed", result);

        // Инструмент был вызван один раз.
        assertEquals(1, tool.invocationCount);
        assertEquals(Map.of("value", "hello"), tool.receivedArguments);

        // Агент обратился к модели дважды:
        // 1. Получил запрос на выполнение инструмента.
        // 2. Получил финальный ответ.
        assertEquals(2, client.requests.size());

        ChatRequest secondRequest = client.requests.get(1);

        // Во второй запрос должна попасть вся история диалога:
        // user -> assistant с tool_call -> tool result.
        assertEquals(3, secondRequest.messages().size());

        ChatMessage assistantMessage = secondRequest.messages().get(1);

        assertEquals("assistant", assistantMessage.role());
        assertEquals(1, assistantMessage.toolCalls().size());
        assertEquals(TOOL_CALL_ID, assistantMessage.toolCalls().get(0).id());

        ChatMessage toolResult = secondRequest.messages().get(2);

        assertEquals("tool", toolResult.role());
        assertEquals("echo", toolResult.toolName());
        assertEquals(TOOL_CALL_ID, toolResult.toolCallId());
        assertEquals("processed:hello", toolResult.content());

        // Проверяем, что описания инструментов также передаются модели.
        assertEquals("echo", secondRequest.tools().get(0).function().name());
    }

    /**
     * Тестовый LLM-клиент.
     *
     * Возвращает заранее подготовленные ответы
     * и сохраняет снимки отправленных запросов.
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

            // Сохраняем копии списков, чтобы последующие изменения
            // истории Agent не изменили ранее отправленный запрос.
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
     * Тестовый инструмент, который возвращает обработанное значение.
     */
    private static class RecordingTool implements AgentTool {

        private int invocationCount;
        private Map<String, Object> receivedArguments;

        @Override
        public ToolDefinition definition() {
            return new ToolDefinition(
                    "function",
                    new FunctionDefinition(
                            "echo",
                            "Returns the received value.",
                            Map.of(
                                    "type", "object",
                                    "properties", Map.of(
                                            "value", Map.of("type", "string")
                                    ),
                                    "required", List.of("value")
                            )
                    )
            );
        }

        @Override
        public String execute(Map<String, Object> arguments) {
            invocationCount++;
            receivedArguments = Map.copyOf(arguments);

            return "processed:" + arguments.get("value");
        }
    }
}
