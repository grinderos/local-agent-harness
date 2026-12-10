package harness.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.model.FunctionCall;
import harness.model.ToolCall;
import harness.model.ToolDefinition;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * HTTP-клиент для OpenAI-compatible API PolyStrata.
 */
public class PolyStrataClient implements ChatClient {

    public static final URI CHAT_ENDPOINT = URI.create("http://127.0.0.1:8080/v1/chat/completions");
    private static final String MODEL = "qwen4-35b-a3b-ud-iq4_xs";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofMinutes(10);
    private static final String REASONING_EFFORT = "high";

    private final URI endpoint;
    private final String apiKey;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    /**
     * Создаёт клиент с настройками по умолчанию.
     * API-ключ необязателен, если PolyStrata не требует авторизацию.
     */
    public PolyStrataClient() {
        this(CHAT_ENDPOINT, System.getenv("POLYSTRATA_API_KEY"));
    }

    public PolyStrataClient(URI endpoint, String apiKey) {
        this.endpoint = Objects.requireNonNull(endpoint, "Endpoint must not be null");

        if (!"http".equalsIgnoreCase(endpoint.getScheme()) && !"https".equalsIgnoreCase(endpoint.getScheme())) {
            throw new IllegalArgumentException("Endpoint must use HTTP or HTTPS");
        }

        this.apiKey = apiKey == null || apiKey.isBlank() ? null : apiKey;

        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .build();

        this.objectMapper = new ObjectMapper();
    }

    @Override
    public String model() {
        return MODEL;
    }

    @Override
    public ChatResponse chat(ChatRequest request) throws IOException {

        Objects.requireNonNull(request, "Chat request must not be null");

        if (request.stream()) {
            throw new IllegalArgumentException("Streaming responses are not supported by this client");
        }

        String requestBody = serializeRequest(request);

        HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                .uri(endpoint)
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8));

        if (apiKey != null) {
            requestBuilder.header("Authorization", "Bearer " + apiKey);
        }

        HttpResponse<String> httpResponse;

        try {
            httpResponse = httpClient.send(
                    requestBuilder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("PolyStrata request was interrupted", e);
        }

        if (httpResponse.statusCode() < 200 || httpResponse.statusCode() >= 300) {
            throw new IOException("PolyStrata returned HTTP " + httpResponse.statusCode() + ": " + httpResponse.body());
        }

        return parseResponse(httpResponse.body(), request.model());
    }

    /**
     * Преобразует внутренний ChatRequest в OpenAI Chat Completions JSON.
     */
    private String serializeRequest(ChatRequest request) throws IOException {

        ObjectNode root = objectMapper.createObjectNode();

        root.put("model", request.model());
        root.put("stream", false);

        // Qwen4 поддерживает reasoning_effort.
        root.put("reasoning_effort", REASONING_EFFORT);

        root.put("temperature", 1.0);
        root.put("top_p", 0.95);
        root.put("top_k", 20);
        root.put("min_p", 0.0);
        root.put("presence_penalty", 0.0);
        root.put("repetition_penalty", 1.0);

        ArrayNode messages = root.putArray("messages");

        if (request.messages() != null) {
            for (ChatMessage message : request.messages()) {
                appendMessage(messages, message);
            }
        }

        if (request.tools() != null && !request.tools().isEmpty()) {
            ArrayNode tools = root.putArray("tools");

            for (ToolDefinition definition : request.tools()) {
                appendToolDefinition(tools, definition);
            }
        }

        return objectMapper.writeValueAsString(root);
    }

    private void appendMessage(ArrayNode messages, ChatMessage message) throws IOException {

        if (message == null || message.role() == null) {
            throw new IllegalArgumentException("Chat message and its role must not be null");
        }

        ObjectNode jsonMessage = messages.addObject();

        jsonMessage.put("role", message.role());

        if (message.content() == null) {
            jsonMessage.putNull("content");
        } else {
            jsonMessage.put("content", message.content());
        }

        // OpenAI требует tool_call_id для результатов инструментов.
        if ("tool".equals(message.role())) {
            if (message.toolCallId() == null || message.toolCallId().isBlank()) {
                throw new IllegalArgumentException("Tool message must contain tool_call_id");
            }
            jsonMessage.put("tool_call_id", message.toolCallId());
        }

        // Передаём предыдущие tool calls модели в истории диалога.
        if (message.toolCalls() != null && !message.toolCalls().isEmpty()) {

            ArrayNode toolCalls = jsonMessage.putArray("tool_calls");

            for (ToolCall toolCall : message.toolCalls()) {

                if (toolCall == null || toolCall.function() == null) {
                    throw new IllegalArgumentException("Invalid tool call in chat history");
                }

                ObjectNode jsonToolCall = toolCalls.addObject();

                jsonToolCall.put("id", toolCall.id());
                jsonToolCall.put("type", "function");

                ObjectNode function = jsonToolCall.putObject("function");

                function.put("name", toolCall.function().name());

                Map<String, Object> arguments = toolCall.function().arguments() == null
                                ? Map.of()
                                : toolCall.function().arguments();

                // В OpenAI API arguments передаётся JSON-строкой.
                function.put(
                        "arguments",
                        objectMapper.writeValueAsString(arguments)
                );
            }
        }
    }

    private void appendToolDefinition(ArrayNode tools, ToolDefinition definition) {

        ObjectNode jsonTool = tools.addObject();

        jsonTool.put("type", definition.type());

        ObjectNode function = jsonTool.putObject("function");

        function.put("name", definition.function().name());
        function.put("description", definition.function().description());

        if (definition.function().parameters() == null) {
            function.putObject("parameters");
        } else {
            function.set("parameters", objectMapper.valueToTree(definition.function().parameters()));
        }
    }

    /**
     * Преобразует OpenAI Chat Completions response во внутренний ChatResponse.
     */
    private ChatResponse parseResponse(String responseBody, String requestedModel) throws IOException {

        JsonNode root = objectMapper.readTree(responseBody);

        JsonNode choices = root.path("choices");

        if (!choices.isArray() || choices.isEmpty()) {
            throw new IOException("PolyStrata response does not contain any choices");
        }

        JsonNode choice = choices.get(0);
        JsonNode message = choice.path("message");

        if (!message.isObject()) {
            throw new IOException("PolyStrata response does not contain an assistant message");
        }

        String role = message.path("role").asText("assistant");

        JsonNode contentNode = message.get("content");

        String content = contentNode == null || contentNode.isNull() ? null : contentNode.asText();

        List<ToolCall> toolCalls = parseToolCalls(message.path("tool_calls"));

        ChatMessage assistantMessage = new ChatMessage(role, content, null, null, null, toolCalls);

        String responseModel = root.path("model").asText(requestedModel);

        return new ChatResponse(responseModel, assistantMessage, true);
    }

    private List<ToolCall> parseToolCalls(JsonNode toolCallsNode) throws IOException {

        if (!toolCallsNode.isArray() || toolCallsNode.isEmpty()) {
            return null;
        }

        List<ToolCall> result = new ArrayList<>();

        for (int i = 0; i < toolCallsNode.size(); i++) {

            JsonNode toolCallNode = toolCallsNode.get(i);
            JsonNode functionNode = toolCallNode.path("function");

            String id = toolCallNode.path("id").asText(null);
            String name = functionNode.path("name").asText(null);

            if (id == null || id.isBlank()) {
                throw new IOException("Tool call does not contain an id");
            }

            if (name == null || name.isBlank()) {
                throw new IOException("Tool call does not contain a function name");
            }

            Map<String, Object> arguments = parseArguments(functionNode.get("arguments"));
            Integer index = toolCallNode.has("index") ? toolCallNode.get("index").asInt() : i;
            FunctionCall functionCall = new FunctionCall(index, name, arguments);

            result.add(new ToolCall(id, functionCall));
        }

        return result;
    }

    /**
     * В OpenAI Chat Completions function.arguments обычно JSON-строка.
     * Дополнительно поддерживаем объект, чтобы не зависеть от конкретного
     * представления arguments на стороне совместимого сервера.
     */
    private Map<String, Object> parseArguments(JsonNode argumentsNode) throws IOException {

        if (argumentsNode == null || argumentsNode.isNull()) {
            return Map.of();
        }

        JsonNode parsedArguments;

        if (argumentsNode.isTextual()) {
            String argumentsJson = argumentsNode.asText();

            if (argumentsJson.isBlank()) {
                return Map.of();
            }
            parsedArguments = objectMapper.readTree(argumentsJson);
        } else {
            parsedArguments = argumentsNode;
        }

        if (parsedArguments == null || !parsedArguments.isObject()) {
            throw new IOException("Tool call arguments must be a JSON object");
        }

        return objectMapper.convertValue(parsedArguments, new TypeReference<Map<String, Object>>() {}
        );
    }
}
