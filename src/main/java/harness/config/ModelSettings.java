package harness.config;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;

/**
 * Non-secret connection settings for one model profile.
 * The API key itself is resolved by ChatClientFactory and is never stored here.
 */
public record ModelSettings(
        ModelProvider provider,
        URI endpoint,
        String model,
        String apiKeyEnvironmentVariable,
        Duration connectTimeout,
        Duration requestTimeout
) {

    public ModelSettings {
        Objects.requireNonNull(provider, "Model provider must not be null");
        Objects.requireNonNull(endpoint, "Endpoint must not be null");
        Objects.requireNonNull(connectTimeout, "Connect timeout must not be null");
        Objects.requireNonNull(requestTimeout, "Request timeout must not be null");

        if (!endpoint.isAbsolute()
                || endpoint.getHost() == null
                || endpoint.getUserInfo() != null
                || !("http".equalsIgnoreCase(endpoint.getScheme())
                || "https".equalsIgnoreCase(endpoint.getScheme()))) {
            throw new IllegalArgumentException("Endpoint must be an absolute HTTP or HTTPS URI without embedded credentials");
        }

        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("Model must not be empty");
        }
        model = model.trim();

        if (connectTimeout.isNegative() || connectTimeout.isZero()) {
            throw new IllegalArgumentException("Connect timeout must be greater than zero");
        }
        if (requestTimeout.isNegative() || requestTimeout.isZero()) {
            throw new IllegalArgumentException("Request timeout must be greater than zero");
        }

        if (apiKeyEnvironmentVariable != null) {
            apiKeyEnvironmentVariable = apiKeyEnvironmentVariable.trim();
            if (apiKeyEnvironmentVariable.isEmpty()) {
                apiKeyEnvironmentVariable = null;
            }
        }
    }

    public static ModelSettings defaultsFor(ModelProvider provider) {
        Objects.requireNonNull(provider, "Model provider must not be null");

        return new ModelSettings(
                provider,
                provider.defaultEndpoint(),
                provider.defaultModel(),
                provider.defaultApiKeyEnvironmentVariable(),
                provider.defaultConnectTimeout(),
                provider.defaultRequestTimeout()
        );
    }
}
