package harness.config;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;

/**
 * Application defaults loaded from the user configuration file and environment variables.
 * Environment variables take precedence over values in config.json. Secrets are not stored here.
 */
public record AppConfig(
        ModelSettings defaultModelSettings,
        Path defaultWorkspace,
        int maxAgentIterations,
        int maxRequestContextChars,
        int maxToolResultChars,
        int maxTaskDurationSeconds,
        int maxTaskToolCalls,
        int maxIdenticalToolCalls,
        Path dataDirectory
) {

    public static final int DEFAULT_MAX_REQUEST_CONTEXT_CHARS = 110_000;
    public static final int DEFAULT_MAX_TOOL_RESULT_CHARS = 15_000;
    public static final int DEFAULT_MAX_TASK_DURATION_SECONDS = 3_600;
    public static final int DEFAULT_MAX_TASK_TOOL_CALLS = 500;
    public static final int DEFAULT_MAX_IDENTICAL_TOOL_CALLS = 3;
    public static final String API_KEY_ENV = "HARNESS_API_KEY_ENV";
    public static final String WORKSPACE_KEY_ENV = "HARNESS_WORKSPACE";
    public static final String DATA_DIRECTORY_ENV = "HARNESS_DATA_DIR";

    /** Retained for callers that construct configuration directly in tests or integrations. */
    public AppConfig(ModelSettings defaultModelSettings, Path defaultWorkspace, int maxAgentIterations) {
        this(
                defaultModelSettings,
                defaultWorkspace,
                maxAgentIterations,
                DEFAULT_MAX_REQUEST_CONTEXT_CHARS,
                DEFAULT_MAX_TOOL_RESULT_CHARS
        );
    }

    /** Retained for callers that already supply the Stage 5.1 context limits. */
    public AppConfig(
            ModelSettings defaultModelSettings,
            Path defaultWorkspace,
            int maxAgentIterations,
            int maxRequestContextChars,
            int maxToolResultChars
    ) {
        this(
                defaultModelSettings,
                defaultWorkspace,
                maxAgentIterations,
                maxRequestContextChars,
                maxToolResultChars,
                DEFAULT_MAX_TASK_DURATION_SECONDS,
                DEFAULT_MAX_TASK_TOOL_CALLS,
                DEFAULT_MAX_IDENTICAL_TOOL_CALLS
        );
    }

    /** Retained for callers that already supply task budget settings. */
    public AppConfig(
            ModelSettings defaultModelSettings,
            Path defaultWorkspace,
            int maxAgentIterations,
            int maxRequestContextChars,
            int maxToolResultChars,
            int maxTaskDurationSeconds,
            int maxTaskToolCalls,
            int maxIdenticalToolCalls
    ) {
        this(
                defaultModelSettings,
                defaultWorkspace,
                maxAgentIterations,
                maxRequestContextChars,
                maxToolResultChars,
                maxTaskDurationSeconds,
                maxTaskToolCalls,
                maxIdenticalToolCalls,
                defaultDataDirectory()
        );
    }

    public AppConfig {
        Objects.requireNonNull(defaultModelSettings, "Default model settings must not be null");
        Objects.requireNonNull(defaultWorkspace, "Default workspace must not be null");
        Objects.requireNonNull(dataDirectory, "Data directory must not be null");

        defaultWorkspace = defaultWorkspace.toAbsolutePath().normalize();
        dataDirectory = dataDirectory.toAbsolutePath().normalize();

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
        if (maxTaskDurationSeconds <= 0) {
            throw new IllegalArgumentException("Maximum task duration must be greater than zero");
        }
        if (maxTaskToolCalls <= 0) {
            throw new IllegalArgumentException("Maximum task tool calls must be greater than zero");
        }
        if (maxIdenticalToolCalls <= 0) {
            throw new IllegalArgumentException("Maximum identical tool calls must be greater than zero");
        }
    }

    /** Loads the default config file and then applies environment-variable overrides. */
    public static AppConfig load() {
        return load(System.getenv(), Path.of(System.getProperty("user.dir")));
    }

    /**
     * Separated from load() to make configuration loading deterministic and testable.
     * Missing config.json is normal; malformed or unsupported files fail explicitly.
     */
    public static AppConfig load(Map<String, String> environment, Path workingDirectory) {
        Objects.requireNonNull(environment, "Environment must not be null");
        Objects.requireNonNull(workingDirectory, "Working directory must not be null");

        AppConfig environmentConfig = fromEnvironment(environment, workingDirectory);
        Path configPath = HarnessConfiguration.resolvePath(environment, workingDirectory,
                environmentConfig.dataDirectory());

        final HarnessConfiguration fileConfig;
        try {
            fileConfig = HarnessConfiguration.load(configPath);
        } catch (IOException | IllegalArgumentException exception) {
            throw new IllegalStateException("Cannot load Harness configuration from " + configPath, exception);
        }

        int maxRequestContextChars = hasValue(environment, "HARNESS_MAX_REQUEST_CONTEXT_CHARS")
                ? environmentConfig.maxRequestContextChars()
                : fileConfig.context().maxRequestContextChars();
        int maxToolResultChars = hasValue(environment, "HARNESS_MAX_TOOL_RESULT_CHARS")
                ? environmentConfig.maxToolResultChars()
                : fileConfig.context().maxToolResultChars();

        return new AppConfig(
                environmentConfig.defaultModelSettings(),
                environmentConfig.defaultWorkspace(),
                environmentConfig.maxAgentIterations(),
                maxRequestContextChars,
                maxToolResultChars,
                environmentConfig.maxTaskDurationSeconds(),
                environmentConfig.maxTaskToolCalls(),
                environmentConfig.maxIdenticalToolCalls(),
                environmentConfig.dataDirectory()
        );
    }

    /**
     * Loads only environment variables. Kept for unit tests and callers that explicitly want
     * deterministic environment-only configuration without reading config.json.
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

        String apiKeyEnvironmentVariable;
        if ((apiKeyEnvironmentVariable = environment.get(API_KEY_ENV)) == null) {
            apiKeyEnvironmentVariable = providerDefaults.apiKeyEnvironmentVariable();
        } else {
            apiKeyEnvironmentVariable = apiKeyEnvironmentVariable.trim();
        }

        java.time.Duration connectTimeout = java.time.Duration.ofSeconds(parsePositiveInt(
                environment,
                "HARNESS_CONNECT_TIMEOUT_SECONDS",
                Math.toIntExact(providerDefaults.connectTimeout().toSeconds())
        ));
        java.time.Duration requestTimeout = java.time.Duration.ofSeconds(parsePositiveInt(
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

        Path workspace = Path.of(
                valueOrDefault(environment, WORKSPACE_KEY_ENV, workingDirectory.toString())
        );

        Path configuredDataDirectory = Path.of(valueOrDefault(
                environment,
                DATA_DIRECTORY_ENV,
                defaultDataDirectory().toString()
        ));
        if (!configuredDataDirectory.isAbsolute()) {
            configuredDataDirectory = workingDirectory.resolve(configuredDataDirectory);
        }

        int maxAgentIterations = parsePositiveInt(environment, "HARNESS_MAX_AGENT_ITERATIONS", 50);
        int maxRequestContextChars = parsePositiveInt(
                environment, "HARNESS_MAX_REQUEST_CONTEXT_CHARS", DEFAULT_MAX_REQUEST_CONTEXT_CHARS);
        int maxToolResultChars = parsePositiveInt(
                environment, "HARNESS_MAX_TOOL_RESULT_CHARS", DEFAULT_MAX_TOOL_RESULT_CHARS);
        int maxTaskDurationSeconds = parsePositiveInt(
                environment, "HARNESS_MAX_TASK_DURATION_SECONDS", DEFAULT_MAX_TASK_DURATION_SECONDS);
        int maxTaskToolCalls = parsePositiveInt(
                environment, "HARNESS_MAX_TASK_TOOL_CALLS", DEFAULT_MAX_TASK_TOOL_CALLS);
        int maxIdenticalToolCalls = parsePositiveInt(
                environment, "HARNESS_MAX_IDENTICAL_TOOL_CALLS", DEFAULT_MAX_IDENTICAL_TOOL_CALLS);

        return new AppConfig(
                modelSettings,
                workspace,
                maxAgentIterations,
                maxRequestContextChars,
                maxToolResultChars,
                maxTaskDurationSeconds,
                maxTaskToolCalls,
                maxIdenticalToolCalls,
                configuredDataDirectory
        );
    }

    private static Path defaultDataDirectory() {
        String userHome = System.getProperty("user.home");
        Path baseDirectory = userHome == null || userHome.isBlank() ? Path.of(".") : Path.of(userHome);
        return baseDirectory.resolve(".local-agent-harness");
    }

    private static boolean hasValue(Map<String, String> environment, String name) {
        String value = environment.get(name);
        return value != null && !value.isBlank();
    }

    private static String valueOrDefault(Map<String, String> environment, String name, String defaultValue) {
        String value = environment.get(name);
        return value == null || value.isBlank() ? defaultValue : value.trim();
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
