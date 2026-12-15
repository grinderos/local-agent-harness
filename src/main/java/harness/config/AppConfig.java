package harness.config;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;

/** Application defaults loaded from environment variables. Secrets are not stored in this object. */
public record AppConfig(
        ModelSettings defaultModelSettings,
        Path defaultWorkspace,
        int maxAgentIterations,
        int maxRequestContextChars,
        int maxToolResultChars
) {

    public static final int DEFAULT_MAX_REQUEST_CONTEXT_CHARS = 100_000;
    public static final int DEFAULT_MAX_TOOL_RESULT_CHARS = 12_000;

    /** Retained for callers that construct configuration directly in tests or integrations. */
    public AppConfig(ModelSettings defaultModelSettings, Path defaultWorkspace, int maxAgentIterations) {
        this(defaultModelSettings, defaultWorkspace, maxAgentIterations,
                DEFAULT_MAX_REQUEST_CONTEXT_CHARS, DEFAULT_MAX_TOOL_RESULT_CHARS);
    }

    public AppConfig {
        Objects.requireNonNull(defaultModelSettings, "Default model settings must not be null");
        Objects.requireNonNull(defaultWorkspace, "Default workspace must not be null");

        defaultWorkspace = defaultWorkspace.toAbsolutePath().normalize();

        if (maxAgentIterations <= 0) {
            throw new IllegalArgumentException("Max agent iterations must be greater than zero");
        }
        if (maxRequestContextChars < 1_024) {
            throw new IllegalArgumentException("Maximum request context size must be at least 1024 characters");
        }
        if (maxToolResultChars < 128 || maxToolResultChars > maxRequestContextChars) {
            throw new IllegalArgumentException(
                    "Maximum tool result size must be at least 128 and no greater than the request context size"
            );
        }
    }

    /** Loads configuration from process environment variables. */
    public static AppConfig load() {
        return fromEnvironment(System.getenv(), Path.of(System.getProperty("user.dir")));
    }

    /**
     * Separated from load() to make configuration parsing deterministic and testable.
     * Supported variables: HARNESS_PROVIDER, HARNESS_ENDPOINT, HARNESS_MODEL,
     * HARNESS_API_KEY_ENV, HARNESS_CONNECT_TIMEOUT_SECONDS, HARNESS_REQUEST_TIMEOUT_SECONDS,
     * HARNESS_WORKSPACE, HARNESS_MAX_AGENT_ITERATIONS, HARNESS_MAX_REQUEST_CONTEXT_CHARS
     * and HARNESS_MAX_TOOL_RESULT_CHARS.
     */
    public static AppConfig fromEnvironment(Map<String, String> environment, Path workingDirectory) {
        Objects.requireNonNull(environment, "Environment must not be null");
        Objects.requireNonNull(workingDirectory, "Working directory must not be null");

        ModelProvider provider = ModelProvider.from(valueOrDefault(environment, "HARNESS_PROVIDER", "polystrata"));
        ModelSettings providerDefaults = ModelSettings.defaultsFor(provider);

        URI endpoint = parseEndpoint(valueOrDefault(
                environment,
                "HARNESS_ENDPOINT",
                providerDefaults.endpoint().toString()
        ));

        String model = valueOrDefault(environment, "HARNESS_MODEL", providerDefaults.model());
        String apiKeyEnvironmentVariable = optionalValue(environment, "HARNESS_API_KEY_ENV");
        if (!environment.containsKey("HARNESS_API_KEY_ENV")) {
            apiKeyEnvironmentVariable = providerDefaults.apiKeyEnvironmentVariable();
        }

        Duration connectTimeout = Duration.ofSeconds(parsePositiveInt(
                environment,
                "HARNESS_CONNECT_TIMEOUT_SECONDS",
                Math.toIntExact(providerDefaults.connectTimeout().toSeconds())
        ));
        Duration requestTimeout = Duration.ofSeconds(parsePositiveInt(
                environment,
                "HARNESS_REQUEST_TIMEOUT_SECONDS",
                Math.toIntExact(providerDefaults.requestTimeout().toSeconds())
        ));

        ModelSettings modelSettings = new ModelSettings(
                provider,
                endpoint,
                model,
                apiKeyEnvironmentVariable,
                connectTimeout,
                requestTimeout
        );

        Path workspace = Path.of(valueOrDefault(
                environment,
                "HARNESS_WORKSPACE",
                workingDirectory.toString()
        ));

        int maxAgentIterations = parsePositiveInt(environment, "HARNESS_MAX_AGENT_ITERATIONS", 50);
        int maxRequestContextChars = parsePositiveInt(
                environment, "HARNESS_MAX_REQUEST_CONTEXT_CHARS", DEFAULT_MAX_REQUEST_CONTEXT_CHARS);
        int maxToolResultChars = parsePositiveInt(
                environment, "HARNESS_MAX_TOOL_RESULT_CHARS", DEFAULT_MAX_TOOL_RESULT_CHARS);

        return new AppConfig(
                modelSettings, workspace, maxAgentIterations, maxRequestContextChars, maxToolResultChars);
    }

    private static String valueOrDefault(Map<String, String> environment, String name, String defaultValue) {
        String value = environment.get(name);
        return value == null || value.isBlank() ? defaultValue : value.trim();
    }

    private static String optionalValue(Map<String, String> environment, String name) {
        String value = environment.get(name);
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static int parsePositiveInt(Map<String, String> environment, String name, int defaultValue) {
        String value = environment.get(name);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }

        try {
            int parsed = Integer.parseInt(value.trim());
            if (parsed <= 0) {
                throw new IllegalArgumentException(name + " must be greater than zero");
            }
            return parsed;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(name + " must be a positive integer", exception);
        }
    }

    private static URI parseEndpoint(String value) {
        try {
            return URI.create(value);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("HARNESS_ENDPOINT is not a valid URI", exception);
        }
    }
}
