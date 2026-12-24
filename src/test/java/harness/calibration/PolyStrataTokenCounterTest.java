package harness.calibration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.FunctionCall;
import harness.model.FunctionDefinition;
import harness.model.ToolCall;
import harness.model.ToolDefinition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class PolyStrataTokenCounterTest {

    private static final String MODEL = "qwen4-35b-a3b-ud-q4_k_xl";
    private HttpServer server;
    private PolyStrataTokenCounter counter;
    private final AtomicReference<String> countRequestBody = new AtomicReference<>();
    private final AtomicReference<String> countAuthorization = new AtomicReference<>();
    private final AtomicReference<Integer> countStatus = new AtomicReference<>(200);
    private final AtomicReference<String> countResponse = new AtomicReference<>("{\"input_tokens\":1234}");
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() throws IOException {
        objectMapper = new ObjectMapper();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/health", exchange -> respond(exchange, 200, "{\"status\":\"ok\",\"max_context\":131072}"));
        server.createContext("/v1/messages/count_tokens", this::handleCount);
        server.start();

        URI chatEndpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/chat/completions");
        counter = new PolyStrataTokenCounter(chatEndpoint, MODEL, "test-key",
                Duration.ofSeconds(2), Duration.ofSeconds(5));
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void shouldReadActiveContextWindowFromHealthEndpoint() throws IOException, InterruptedException {
        assertEquals(131072, counter.getContextWindowTokens());
    }

    @Test
    void shouldCountTokensAndConvertSystemToolCallsAndToolResults() throws IOException, InterruptedException {
        ToolDefinition tool = new ToolDefinition("function", new FunctionDefinition(
                "read_file", "Read a workspace file.",
                Map.of("type", "object", "properties", Map.of("path", Map.of("type", "string")),
                        "required", List.of("path"))));
        ChatMessage toolCall = new ChatMessage("assistant", null, null, null, null,
                List.of(new ToolCall("call-1", new FunctionCall(0, "read_file", Map.of("path", "pom.xml")))));
        ChatRequest request = new ChatRequest(MODEL, List.of(
                new ChatMessage("system", "System prompt", null, null, null, null),
                ChatMessage.user("Read the build file"),
                toolCall,
                ChatMessage.tool("read_file", "call-1", "<project/>"),
                ChatMessage.assistant("The build file was read.")
        ), false, List.of(tool));

        assertEquals(1234, counter.countInputTokens(request));

        JsonNode sent = objectMapper.readTree(countRequestBody.get());
        assertEquals(MODEL, sent.path("model").asText());
        assertEquals("System prompt", sent.path("system").asText());
        assertEquals("user", sent.path("messages").get(0).path("role").asText());
        assertEquals("tool_use", sent.path("messages").get(1).path("content").get(0).path("type").asText());
        assertEquals("call-1", sent.path("messages").get(1).path("content").get(0).path("id").asText());
        assertEquals("tool_result", sent.path("messages").get(2).path("content").get(0).path("type").asText());
        assertEquals("call-1", sent.path("messages").get(2).path("content").get(0).path("tool_use_id").asText());
        assertEquals("read_file", sent.path("tools").get(0).path("name").asText());
        assertEquals("Bearer test-key", countAuthorization.get());
    }

    @Test
    void shouldRejectServerErrors() {
        countStatus.set(503);
        countResponse.set("{\"error\":{\"message\":\"tokenizer unavailable\"}}");
        IOException exception = assertThrows(IOException.class,
                () -> counter.countInputTokens(new ChatRequest(MODEL, List.of(ChatMessage.user("hello")), false, List.of())));
        assertTrue(exception.getMessage().contains("HTTP 503"));
        assertTrue(exception.getMessage().contains("tokenizer unavailable"));
    }

    @Test
    void shouldRejectResponseWithoutInputTokens() {
        countResponse.set("{\"ok\":true}");
        IOException exception = assertThrows(IOException.class,
                () -> counter.countInputTokens(new ChatRequest(MODEL, List.of(ChatMessage.user("hello")), false, List.of())));
        assertTrue(exception.getMessage().contains("input_tokens"));
    }

    private void handleCount(HttpExchange exchange) throws IOException {
        try {
            countRequestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            countAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            respond(exchange, countStatus.get(), countResponse.get());
        } finally {
            exchange.close();
        }
    }

    private void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] response = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, response.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(response);
        }
    }
}
