package harness.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.FunctionCall;
import harness.model.ToolCall;
import harness.model.ToolDefinition;
import harness.model.FunctionDefinition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class PolyStrataClientTest {

    private static final String MODEL = "qwen4-35b-a3b-ud-iq4_xs";
    private static final String ENDPOINT_PATH = "/v1/chat/completions";
    private static final String SUCCESS_RESPONSE = """
            {
              "id": "chatcmpl-test",
              "object": "chat.completion",
              "model": "qwen4-35b-a3b-ud-iq4_xs",
              "choices": [
                {
                  "index": 0,
                  "message": {
                    "role": "assistant",
                    "content": "Привет! PolyStrata подключена."
                  },
                  "finish_reason": "stop"
                }
              ]
            }
            """;

    private HttpServer server;
    private PolyStrataClient client;
    private ObjectMapper objectMapper;

    private final AtomicReference<String> requestBody = new AtomicReference<>();

    private final AtomicReference<String> responseBody = new AtomicReference<>();

    private final AtomicReference<String> authorizationHeader = new AtomicReference<>();

    private final AtomicInteger responseStatus = new AtomicInteger(200);

    @BeforeEach
    void setUp() throws IOException {
        objectMapper = new ObjectMapper();
        responseBody.set(SUCCESS_RESPONSE);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

        server.createContext(ENDPOINT_PATH, this::handleRequest);
        server.start();

        URI endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + ENDPOINT_PATH);

        client = new PolyStrataClient(endpoint, "test-api-key");
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void shouldSendOpenAiCompatibleRequestAndParseTextResponse() throws IOException {
        // Arrange
        ChatRequest request = new ChatRequest(
                MODEL,
                List.of(ChatMessage.user("Привет")),
                false,
                List.of()
        );

        // Act
        var result = client.chat(request);

        // Assert: ответ модели
        assertEquals(MODEL, result.model());
        assertEquals(
                "assistant",
                result.message().role()
        );
        assertEquals(
                "Привет! PolyStrata подключена.",
                result.message().content()
        );
        assertTrue(result.done());

        // Assert: HTTP-запрос
        JsonNode jsonRequest = objectMapper.readTree(
                requestBody.get()
        );

        assertEquals(
                MODEL,
                jsonRequest.path("model").asText()
        );

        assertFalse(
                jsonRequest.path("stream").asBoolean()
        );

        assertEquals(
                "high",
                jsonRequest.path("reasoning_effort").asText()
        );

        assertEquals(
                "Привет",
                jsonRequest.path("messages")
                        .get(0)
                        .path("content")
                        .asText()
        );

        assertEquals(
                "Bearer test-api-key",
                authorizationHeader.get()
        );
    }

    @Test
    void shouldSerializeToolsAndParseToolCalls() throws IOException {
        // Arrange
        responseBody.set("""
                {
                  "model": "strata",
                  "choices": [
                    {
                      "index": 0,
                      "message": {
                        "role": "assistant",
                        "content": null,
                        "tool_calls": [
                          {
                            "id": "call-response-1",
                            "type": "function",
                            "function": {
                              "name": "read_file",
                              "arguments": "{\\"path\\":\\"src/main/java/harness/Main.java\\"}"
                            }
                          }
                        ]
                      },
                      "finish_reason": "tool_calls"
                    }
                  ]
                }
                """);

        ToolDefinition readFileDefinition = new ToolDefinition(
                "function",
                new FunctionDefinition(
                        "read_file",
                        "Read a file",
                        Map.of(
                                "type", "object",
                                "properties", Map.of(
                                        "path", Map.of(
                                                "type", "string"
                                        )
                                ),
                                "required", List.of("path")
                        )
                )
        );

        ChatMessage assistantWithToolCall = new ChatMessage(
                "assistant",
                null,
                null,
                null,
                null,
                List.of(
                        new ToolCall(
                                "call-1",
                                new FunctionCall(
                                        0,
                                        "read_file",
                                        Map.of("path", "pom.xml")
                                )
                        )
                )
        );

        ChatMessage toolResult = ChatMessage.tool(
                "read_file",
                "call-1",
                "<project/>"
        );

        ChatRequest request = new ChatRequest(
                MODEL,
                List.of(
                        ChatMessage.user("Прочитай pom.xml"),
                        assistantWithToolCall,
                        toolResult
                ),
                false,
                List.of(readFileDefinition)
        );

        // Act
        var result = client.chat(request);

        // Assert: сериализация запроса
        JsonNode jsonRequest = objectMapper.readTree(
                requestBody.get()
        );

        JsonNode messages = jsonRequest.path("messages");

        assertEquals(
                "call-1",
                messages.get(2).path("tool_call_id").asText()
        );

        assertEquals(
                "<project/>",
                messages.get(2).path("content").asText()
        );

        JsonNode serializedToolCall = messages.get(1)
                .path("tool_calls")
                .get(0);

        assertEquals(
                "call-1",
                serializedToolCall.path("id").asText()
        );

        assertEquals(
                "read_file",
                serializedToolCall.path("function")
                        .path("name")
                        .asText()
        );

        String serializedArguments = serializedToolCall
                .path("function")
                .path("arguments")
                .asText();

        JsonNode parsedArguments = objectMapper.readTree(
                serializedArguments
        );

        assertEquals(
                "pom.xml",
                parsedArguments.path("path").asText()
        );

        assertEquals(
                "read_file",
                jsonRequest.path("tools")
                        .get(0)
                        .path("function")
                        .path("name")
                        .asText()
        );

        // Assert: разбор ответа с tool_calls
        assertEquals(1, result.message().toolCalls().size());

        ToolCall returnedToolCall =
                result.message().toolCalls().get(0);

        assertEquals(
                "call-response-1",
                returnedToolCall.id()
        );

        assertEquals(
                "read_file",
                returnedToolCall.function().name()
        );

        assertEquals(
                "src/main/java/harness/Main.java",
                returnedToolCall.function()
                        .arguments()
                        .get("path")
        );
    }

    @Test
    void shouldSupportToolCallArgumentsAsJsonObject() throws IOException {
        // Arrange
        responseBody.set("""
                {
                  "model": "strata",
                  "choices": [
                    {
                      "message": {
                        "role": "assistant",
                        "content": null,
                        "tool_calls": [
                          {
                            "id": "call-object",
                            "type": "function",
                            "function": {
                              "name": "read_file",
                              "arguments": {
                                "path": "pom.xml"
                              }
                            }
                          }
                        ]
                      },
                      "finish_reason": "tool_calls"
                    }
                  ]
                }
                """);

        // Act
        var result = client.chat(
                new ChatRequest(
                        MODEL,
                        List.of(ChatMessage.user("Read pom.xml")),
                        false,
                        List.of()
                )
        );

        // Assert
        assertEquals(
                "pom.xml",
                result.message()
                        .toolCalls()
                        .get(0)
                        .function()
                        .arguments()
                        .get("path")
        );
    }

    @Test
    void shouldThrowIOExceptionWhenServerReturnsError() {

        // Arrange
        responseStatus.set(401);
        responseBody.set("""
                {
                  "error": {
                    "message": "Unauthorized"
                  }
                }
                """);

        // Act & Assert
        IOException exception = assertThrows(
                IOException.class,
                () -> client.chat(
                        new ChatRequest(
                                MODEL,
                                List.of(ChatMessage.user("Hello")),
                                false,
                                List.of()
                        )
                )
        );

        assertTrue(exception.getMessage().contains("HTTP 401"));
        assertTrue(exception.getMessage().contains("Unauthorized"));
    }

    @Test
    void shouldRejectStreamingRequests() {

        // Arrange
        ChatRequest request = new ChatRequest(
                MODEL,
                List.of(ChatMessage.user("Hello")),
                true,
                List.of()
        );

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> client.chat(request)
        );

        assertNull(requestBody.get());
    }

    private void handleRequest(HttpExchange exchange)
            throws IOException {

        try {
            requestBody.set(
                    new String(
                            exchange.getRequestBody().readAllBytes(),
                            StandardCharsets.UTF_8
                    )
            );

            authorizationHeader.set(
                    exchange.getRequestHeaders()
                            .getFirst("Authorization")
            );

            byte[] response = responseBody.get()
                    .getBytes(StandardCharsets.UTF_8);

            exchange.getResponseHeaders().set(
                    "Content-Type",
                    "application/json; charset=utf-8"
            );

            exchange.sendResponseHeaders(
                    responseStatus.get(),
                    response.length
            );

            try (OutputStream output = exchange.getResponseBody()) {
                output.write(response);
            }

        } finally {
            exchange.close();
        }
    }
}
