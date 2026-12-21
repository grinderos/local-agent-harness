package harness.config;

import java.net.URI;
import java.time.Duration;
import java.util.Arrays;

/** Supported inference providers and their initial connection defaults. */
public enum ModelProvider {

    OLLAMA(
            "ollama",
            URI.create("http://localhost:11434/api/chat"),
            "qwen3.5:9b",
            null,
            Duration.ofSeconds(10),
            Duration.ofMinutes(5)
    ),
    POLYSTRATA(
            "polystrata",
            URI.create("http://127.0.0.1:8080/v1/chat/completions"),
            "qwen4-35b-a3b-ud-q4_k_xl",
            "POLYSTRATA_API_KEY",
            Duration.ofSeconds(10),
            Duration.ofMinutes(10)
    );

    private final String id;
    private final URI defaultEndpoint;
    private final String defaultModel;
    private final String defaultApiKeyEnvironmentVariable;
    private final Duration defaultConnectTimeout;
    private final Duration defaultRequestTimeout;

    ModelProvider(
            String id,
            URI defaultEndpoint,
            String defaultModel,
            String defaultApiKeyEnvironmentVariable,
            Duration defaultConnectTimeout,
            Duration defaultRequestTimeout
    ) {
        this.id = id;
        this.defaultEndpoint = defaultEndpoint;
        this.defaultModel = defaultModel;
        this.defaultApiKeyEnvironmentVariable = defaultApiKeyEnvironmentVariable;
        this.defaultConnectTimeout = defaultConnectTimeout;
        this.defaultRequestTimeout = defaultRequestTimeout;
    }

    public String id() {
        return id;
    }

    public URI defaultEndpoint() {
        return defaultEndpoint;
    }

    public String defaultModel() {
        return defaultModel;
    }

    public String defaultApiKeyEnvironmentVariable() {
        return defaultApiKeyEnvironmentVariable;
    }

    public Duration defaultConnectTimeout() {
        return defaultConnectTimeout;
    }

    public Duration defaultRequestTimeout() {
        return defaultRequestTimeout;
    }

    public static ModelProvider from(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Model provider must not be empty");
        }

        String normalized = value.trim();
        return Arrays.stream(values())
                .filter(provider -> provider.id.equalsIgnoreCase(normalized))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unsupported model provider: " + value));
    }
}
