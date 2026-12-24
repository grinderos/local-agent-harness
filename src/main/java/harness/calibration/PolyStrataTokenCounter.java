package harness.calibration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ToolCall;
import harness.model.ToolDefinition;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Calls PolyStrata's native Anthropic-compatible token-count endpoint. No model generation is performed.
 * Harness ChatRequest objects are converted to the equivalent Anthropic Messages shape accepted by
 * /v1/messages/count_tokens.
 */
public final class PolyStrataTokenCounter {

    private static final String CHAT_SUFFIX = "/v1/chat/completions";
    private static final String TOKEN_COUNT_SUFFIX = "/v1/messages/count_tokens";
    private static final String HEALTH_SUFFIX = "/health";

    private final String model;
    private final String apiKey;
    private final URI tokenCountEndpoint;
    private final URI healthEndpoint;
    private final HttpClient httpClient;
    private final Duration requestTimeout;
    private final ObjectMapper objectMapper;

    public PolyStrataTokenCounter(
            URI chatCompletionsEndpoint,
            String model,
            String apiKey,
            Duration connectTimeout,
            Duration requestTimeout
    ) {
        Objects.requireNonNull(chatCompletionsEndpoint, "Chat endpoint must not be null");
        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("Model name must not be empty");
        }
        this.model = model.trim();
        this.apiKey = apiKey == null || apiKey.isBlank() ? null : apiKey.trim();
        this.tokenCountEndpoint = endpointFor(chatCompletionsEndpoint, TOKEN_COUNT_SUFFIX);
        this.healthEndpoint = endpointFor(chatCompletionsEndpoint, HEALTH_SUFFIX);
        this.requestTimeout = requirePositive(requestTimeout, "Request timeout");
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(requirePositive(connectTimeout, "Connect timeout"))
                .build();
        this.objectMapper = new ObjectMapper();
    }

    /** Returns the active server context size reported by PolyStrata's /health endpoint. */
    public int getContextWindowTokens() throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(healthEndpoint)
                .timeout(requestTimeout)
                .header("Accept", "application/json")
                .GET();
        addAuthorization(request);

        HttpResponse<String> response = httpClient.send(
                request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        ensureSuccess(response, "PolyStrata health check");

        JsonNode root = objectMapper.readTree(response.body());
        JsonNode maxContext = root.get("max_context");
        if (maxContext == null || !maxContext.canConvertToInt() || maxContext.intValue() <= 0) {
            throw new IOException("PolyStrata /health response does not contain a positive max_context value");
        }
        return maxContext.intValue();
    }

    /** Counts the input tokens for one Harness request, including converted tool schemas and history. */
    public int countInputTokens(ChatRequest request) throws IOException, InterruptedException {
        Objects.requireNonNull(request, "Chat request must not be null");
        ObjectNode body = toAnthropicCountRequest(request);
        String requestBody = objectMapper.writeValueAsString(body);

        HttpRequest.Builder httpRequest = HttpRequest.newBuilder()
                .uri(tokenCountEndpoint)
                .timeout(requestTimeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8));
        addAuthorization(httpRequest);

        HttpResponse<String> response = httpClient.send(
                httpRequest.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        ensureSuccess(response, "PolyStrata token count");

        JsonNode root = objectMapper.readTree(response.body());
        JsonNode inputTokens = root.get("input_tokens");
        if (inputTokens == null || !inputTokens.canConvertToInt() || inputTokens.intValue() < 0) {
            throw new IOException("PolyStrata token count response does not contain a valid input_tokens value");
        }
        return inputTokens.intValue();
    }

    /**
     * Converts the OpenAI-compatible Harness request into an Anthropic Messages request.
     * PolyStrata exposes its token-count endpoint on the Anthropic route, not the OpenAI route.
     */
    ObjectNode toAnthropicCountRequest(ChatRequest request) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("model", request.model() == null || request.model().isBlank() ? model : request.model());

        ArrayNode messages = root.putArray("messages");
        StringBuilder system = new StringBuilder();
        List<ChatMessage> sourceMessages = request.messages() == null ? List.of() : request.messages();

        for (int i = 0; i < sourceMessages.size(); i++) {
            ChatMessage message = sourceMessages.get(i);
            if (message == null || message.role() == null) {
                throw new IllegalArgumentException("Chat request contains a message without a role");
            }
            String role = message.role();
            if ("system".equals(role) || "developer".equals(role)) {
                appendSystemText(system, message.content());
                continue;
            }
            if ("tool".equals(role)) {
                ArrayNode toolResults = objectMapper.createArrayNode();
                while (i < sourceMessages.size()) {
                    ChatMessage toolMessage = sourceMessages.get(i);
                    if (toolMessage == null || !"tool".equals(toolMessage.role())) {
                        break;
                    }
                    if (toolMessage.toolCallId() == null || toolMessage.toolCallId().isBlank()) {
                        throw new IllegalArgumentException("Tool result is missing tool_call_id");
                    }
                    ObjectNode result = toolResults.addObject();
                    result.put("type", "tool_result");
                    result.put("tool_use_id", toolMessage.toolCallId());
                    result.put("content", toolMessage.content() == null ? "" : toolMessage.content());
                    i++;
                }
                i--;
                ObjectNode userMessage = messages.addObject();
                userMessage.put("role", "user");
                userMessage.set("content", toolResults);
                continue;
            }
            if (!"user".equals(role) && !"assistant".equals(role)) {
                throw new IllegalArgumentException("Unsupported message role for PolyStrata token counting: " + role);
            }

            ArrayNode content = objectMapper.createArrayNode();
            if (message.content() != null && !message.content().isEmpty()) {
                ObjectNode text = content.addObject();
                text.put("type", "text");
                text.put("text", message.content());
            }
            if ("assistant".equals(role) && message.toolCalls() != null) {
                for (ToolCall toolCall : message.toolCalls()) {
                    if (toolCall == null || toolCall.id() == null || toolCall.id().isBlank()
                            || toolCall.function() == null
                            || toolCall.function().name() == null || toolCall.function().name().isBlank()) {
                        throw new IllegalArgumentException("Assistant message contains an invalid tool call");
                    }
                    ObjectNode toolUse = content.addObject();
                    toolUse.put("type", "tool_use");
                    toolUse.put("id", toolCall.id());
                    toolUse.put("name", toolCall.function().name());
                    Map<String, Object> input = toolCall.function().arguments() == null
                            ? Map.of() : toolCall.function().arguments();
                    toolUse.set("input", objectMapper.valueToTree(input));
                }
            }

            if (content.isEmpty()) {
                continue;
            }
            ObjectNode anthropicMessage = messages.addObject();
            anthropicMessage.put("role", role);
            if (content.size() == 1 && "text".equals(content.get(0).path("type").asText())) {
                anthropicMessage.put("content", content.get(0).path("text").asText());
            } else {
                anthropicMessage.set("content", content);
            }
        }

        if (!system.isEmpty()) {
            root.put("system", system.toString());
        }

        if (request.tools() != null && !request.tools().isEmpty()) {
            ArrayNode tools = root.putArray("tools");
            for (ToolDefinition definition : request.tools()) {
                if (definition == null || definition.function() == null
                        || definition.function().name() == null || definition.function().name().isBlank()) {
                    throw new IllegalArgumentException("Chat request contains an invalid tool definition");
                }
                ObjectNode tool = tools.addObject();
                tool.put("name", definition.function().name());
                if (definition.function().description() != null) {
                    tool.put("description", definition.function().description());
                }
                if (definition.function().parameters() == null) {
                    ObjectNode schema = tool.putObject("input_schema");
                    schema.put("type", "object");
                    schema.putObject("properties");
                } else {
                    JsonNode schema = objectMapper.valueToTree(definition.function().parameters());
                    tool.set("input_schema", schema);
                }
            }
        }
        return root;
    }

    private void appendSystemText(StringBuilder system, String value) {
        if (value == null || value.isEmpty()) {
            return;
        }
        if (!system.isEmpty()) {
            system.append("\n\n");
        }
        system.append(value);
    }

    private void addAuthorization(HttpRequest.Builder request) {
        if (apiKey != null) {
            request.header("Authorization", "Bearer " + apiKey);
        }
    }

    private void ensureSuccess(HttpResponse<String> response, String operation) throws IOException {
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            String body = response.body() == null ? "" : response.body();
            if (body.length() > 2_000) {
                body = body.substring(0, 2_000) + "...";
            }
            throw new IOException(operation + " returned HTTP " + response.statusCode() + ": " + body);
        }
    }

    private static URI endpointFor(URI chatEndpoint, String suffix) {
        String path = chatEndpoint.getPath();
        while (path.endsWith("/") && path.length() > 1) {
            path = path.substring(0, path.length() - 1);
        }
        if (!path.endsWith(CHAT_SUFFIX)) {
            throw new IllegalArgumentException(
                    "HARNESS_ENDPOINT must end with " + CHAT_SUFFIX
                            + " to derive PolyStrata's health and token-count endpoints; "
                            + "configure the standard PolyStrata chat endpoint first");
        }
        String basePath = path.substring(0, path.length() - CHAT_SUFFIX.length());
        try {
            return new URI(chatEndpoint.getScheme(), null, chatEndpoint.getHost(), chatEndpoint.getPort(),
                    basePath + suffix, null, null);
        } catch (Exception exception) {
            throw new IllegalArgumentException("Cannot derive PolyStrata endpoint from " + chatEndpoint, exception);
        }
    }

    private static Duration requirePositive(Duration duration, String name) {
        Objects.requireNonNull(duration, name + " must not be null");
        if (duration.isNegative() || duration.isZero()) {
            throw new IllegalArgumentException(name + " must be greater than zero");
        }
        return duration;
    }
}
