package harness.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import harness.cancellation.CancellationToken;
import harness.model.ChatRequest;
import harness.model.ChatResponse;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;

/** HTTP client for the Ollama chat endpoint. */
public class OllamaClient implements ChatClient {

    public static final URI DEFAULT_CHAT_ENDPOINT = URI.create("http://localhost:11434/api/chat");
    public static final String DEFAULT_MODEL = "qwen3.5:9b";
    private static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofMinutes(5);

    private final URI endpoint;
    private final String model;
    private final Duration requestTimeout;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public OllamaClient() {
        this(DEFAULT_CHAT_ENDPOINT, DEFAULT_MODEL);
    }

    public OllamaClient(URI endpoint, String model) {
        this(endpoint, model, DEFAULT_CONNECT_TIMEOUT, DEFAULT_REQUEST_TIMEOUT);
    }

    public OllamaClient(URI endpoint, String model, Duration connectTimeout, Duration requestTimeout) {
        this.endpoint = validateEndpoint(endpoint);
        this.model = validateModel(model);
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

        String requestBody = objectMapper.writeValueAsString(request);
        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(endpoint)
                .timeout(requestTimeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> httpResponse = CancellableHttp.send(
                httpClient, httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8),
                cancellationToken, "Ollama");
        if (httpResponse.statusCode() < 200 || httpResponse.statusCode() >= 300) {
            throw new IOException("Ollama returned HTTP " + httpResponse.statusCode() + ": " + httpResponse.body());
        }
        cancellationToken.throwIfCancellationRequested();
        ChatResponse response = objectMapper.readValue(httpResponse.body(), ChatResponse.class);
        cancellationToken.throwIfCancellationRequested();
        return response;
    }

    private static URI validateEndpoint(URI endpoint) {
        Objects.requireNonNull(endpoint, "Endpoint must not be null");
        if (!endpoint.isAbsolute()
                || endpoint.getHost() == null
                || !("http".equalsIgnoreCase(endpoint.getScheme())
                || "https".equalsIgnoreCase(endpoint.getScheme()))) {
            throw new IllegalArgumentException("Endpoint must be an absolute HTTP or HTTPS URI");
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
