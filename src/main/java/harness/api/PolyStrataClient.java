package harness.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import harness.cancellation.CancellationToken;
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

/** HTTP client for the OpenAI-compatible PolyStrata API. */
public class PolyStrataClient implements ChatClient {

    public static final URI CHAT_ENDPOINT = URI.create("http://127.0.0.1:8080/v1/chat/completions");
    public static final String DEFAULT_MODEL = "qwen4-35b-a3b-ud-iq4_xs";
    private static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofMinutes(10);
    private static final String REASONING_EFFORT = "high";

    private final URI endpoint;
    private final String apiKey;
    private final String model;
    private final Duration requestTimeout;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    /** Creates a client with defaults. The API key is optional. */
    public PolyStrataClient() {
        this(CHAT_ENDPOINT, System.getenv("POLYSTRATA_API_KEY"));
    }

    /** Retained for compatibility with existing callers and tests. */
    public PolyStrataClient(URI endpoint, String apiKey) {
        this(endpoint, apiKey, DEFAULT_MODEL);
    }

    public PolyStrataClient(URI endpoint, String apiKey, String model) {
        this(endpoint, apiKey, model, DEFAULT_CONNECT_TIMEOUT, DEFAULT_REQUEST_TIMEOUT);
    }

    public PolyStrataClient(
            URI endpoint,
            String apiKey,
            String model,
            Duration connectTimeout,
            Duration requestTimeout
    ) {
        this.endpoint = validateEndpoint(endpoint);
        this.model = validateModel(model);
        this.apiKey = apiKey == null || apiKey.isBlank() ? null : apiKey;
        this.requestTimeout = validateTimeout(requestTimeout, "Request timeout");
        Duration validatedConnectTimeout = validateTimeout(connectTimeout, "Connect timeout");
        this.httpClient = HttpClient.newBuilder().connectTimeout(validatedConnectTimeout).build();
        this.objectMapper = new ObjectMapper();
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public ChatResponse chat(ChatRequest request) throws IOException {
        return chat(request, CancellationToken.none());
    }

    @Override
    public ChatResponse chat(ChatRequest request, CancellationToken cancellationToken) throws IOException {
        Objects.requireNonNull(request, "Chat request must not be null");
        Objects.requireNonNull(cancellationToken, "Cancellation token must not be null");
        cancellationToken.throwIfCancellationRequested();

        if (request.stream()) {
            throw new IllegalArgumentException("Streaming responses are not supported by this client");
        }

        String requestBody = serializeRequest(request);
        HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                .uri(endpoint)
                .timeout(requestTimeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8));
        if (apiKey != null) {
            requestBuilder.header("Authorization", "Bearer " + apiKey);
        }

        HttpResponse<String> httpResponse = CancellableHttp.send(
                httpClient, requestBuilder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8),
                cancellationToken, "PolyStrata");
        if (httpResponse.statusCode() < 200 || httpResponse.statusCode() >= 300) {
            throw new IOException("PolyStrata returned HTTP " + httpResponse.statusCode() + ": " + httpResponse.body());
        }
        cancellationToken.throwIfCancellationRequested();
        ChatResponse response = parseResponse(httpResponse.body(), request.model());
        cancellationToken.throwIfCancellationRequested();
        return response;
    }

    private String serializeRequest(ChatRequest request) throws IOException {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("model", request.model());
        root.put("stream", false);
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
        if ("tool".equals(message.role())) {
            if (message.toolCallId() == null || message.toolCallId().isBlank()) {
                throw new IllegalArgumentException("Tool message must contain tool_call_id");
            }
            jsonMessage.put("tool_call_id", message.toolCallId());
        }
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
                        ? Map.of() : toolCall.function().arguments();
                function.put("arguments", objectMapper.writeValueAsString(arguments));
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

    private ChatResponse parseResponse(String responseBody, String requestedModel) throws IOException {
        JsonNode root = objectMapper.readTree(responseBody);
        JsonNode choices = root.path("choices");
        if (!choices.isArray() || choices.isEmpty()) {
            throw new IOException("PolyStrata response does not contain any choices");
        }
        JsonNode message = choices.get(0).path("message");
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
            result.add(new ToolCall(id, new FunctionCall(index, name, arguments)));
        }
        return result;
    }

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
        return objectMapper.convertValue(parsedArguments, new TypeReference<Map<String, Object>>() { });
    }

    private static URI validateEndpoint(URI endpoint) {
        Objects.requireNonNull(endpoint, "Endpoint must not be null");
        if (!endpoint.isAbsolute()
                || endpoint.getHost() == null
                || endpoint.getUserInfo() != null
                || !("http".equalsIgnoreCase(endpoint.getScheme())
                || "https".equalsIgnoreCase(endpoint.getScheme()))) {
            throw new IllegalArgumentException(
                    "Endpoint must be an absolute HTTP or HTTPS URI without embedded credentials");
        }
        return endpoint;
    }

    private static String validateModel(String model) {
        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("Model must not be empty");
        }
        return model.trim();
    }

    private static Duration validateTimeout(Duration timeout, String name) {
        Objects.requireNonNull(timeout, name + " must not be null");
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException(name + " must be greater than zero");
        }
        return timeout;
    }
}
