package harness.calibration;

import harness.config.AppConfig;
import harness.config.HarnessConfiguration;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.agent.context.ContextManager;
import harness.model.ChatRequest;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Runs context calibration as a standalone command without starting the interactive Harness. */
public final class ContextCalibrationCommand {

    public static final String FLAG = "--calibrate-context";
    private static final String CONTEXT_WINDOW_ENV = "HARNESS_CONTEXT_WINDOW_TOKENS";

    private final java.io.PrintStream output;

    public ContextCalibrationCommand() {
        this(System.out);
    }

    ContextCalibrationCommand(java.io.PrintStream output) {
        this.output = output;
    }

    public void run() throws IOException, InterruptedException {
        Map<String, String> environment = System.getenv();
        Path workingDirectory = Path.of(System.getProperty("user.dir"));
        AppConfig appConfig = AppConfig.load(environment, workingDirectory);
        ModelSettings modelSettings = appConfig.defaultModelSettings();

        if (modelSettings.provider() != ModelProvider.POLYSTRATA) {
            throw new IllegalStateException("Context calibration currently supports PolyStrata only. "
                    + "Set HARNESS_PROVIDER=polystrata and retry.");
        }

        Path configPath = HarnessConfiguration.resolvePath(environment, workingDirectory, appConfig.dataDirectory());
        HarnessConfiguration configuration = HarnessConfiguration.load(configPath);
        HarnessConfiguration.Calibration calibration = configuration.calibration();
        String apiKey = resolveApiKey(modelSettings.apiKeyEnvironmentVariable(), environment);

        PolyStrataTokenCounter tokenCounter = new PolyStrataTokenCounter(
                modelSettings.endpoint(),
                modelSettings.model(),
                apiKey,
                modelSettings.connectTimeout(),
                modelSettings.requestTimeout()
        );

        int contextWindowTokens = configuredContextWindow(environment);
        if (contextWindowTokens == 0) {
            contextWindowTokens = tokenCounter.getContextWindowTokens();
        }

        List<ContextCalibrationSampleFactory.Sample> samples =
                ContextCalibrationSampleFactory.create(modelSettings.model());
        List<ContextCalibrationMath.Measurement> measurements = new ArrayList<>();

        output.println("PolyStrata context calibration");
        output.println("Model: " + modelSettings.model());
        output.println("Context window: " + contextWindowTokens + " tokens");
        output.println("Token-count endpoint: " + PolyStrataTokenCounterEndpoint.describe(modelSettings.endpoint()));
        output.println();
        output.printf(Locale.ROOT, "%-28s %12s %12s %16s%n", "Sample", "Chars", "Tokens", "Tokens/char");
        output.println("-".repeat(74));

        for (ContextCalibrationSampleFactory.Sample sample : samples) {
            ChatRequest request = sample.request();
            int chars = ContextManager.serializedSizeInChars(request);
            int tokens = tokenCounter.countInputTokens(request);
            ContextCalibrationMath.Measurement measurement =
                    new ContextCalibrationMath.Measurement(sample.name(), chars, tokens);
            measurements.add(measurement);
            output.printf(Locale.ROOT, "%-28s %,12d %,12d %16.5f%n",
                    sample.name(), chars, tokens, measurement.tokensPerCharacter());
        }

        ContextCalibrationMath.Result result = ContextCalibrationMath.calculate(
                measurements,
                contextWindowTokens,
                calibration.maxOutputTokens(),
                calibration.safetyMarginTokens(),
                calibration.maxToolResultTokens(),
                calibration.safetyFactor()
        );

        HarnessConfiguration updatedConfiguration = configuration.withCalibrationResult(
                modelSettings.provider().id(),
                modelSettings.model(),
                result.contextWindowTokens(),
                result.weightedAverageTokensPerCharacter(),
                result.recommendedTokensPerCharacter(),
                result.maxRequestContextChars(),
                result.maxToolResultChars()
        );

        output.println();
        output.println("Calculation");
        output.printf(Locale.ROOT, "Weighted average:       %.5f tokens/char%n", result.weightedAverageTokensPerCharacter());
        output.printf(Locale.ROOT, "Maximum sample:         %s (%.5f tokens/char)%n",
                result.maximumSampleName(), result.maximumObservedTokensPerCharacter());
        output.printf(Locale.ROOT, "Recommended coefficient: %.5f tokens/char (maximum sample × %.2f)%n",
                result.recommendedTokensPerCharacter(), result.safetyFactor());
        output.printf(Locale.ROOT, "Input budget:            %,d tokens (%d context - %d output reserve - %d safety margin)%n",
                result.inputTokenBudget(), result.contextWindowTokens(), result.maxOutputTokens(),
                result.safetyMarginTokens());
        output.printf(Locale.ROOT, "Max request characters:  %,d%n", result.maxRequestContextChars());
        output.printf(Locale.ROOT, "Max tool result chars:   %,d (budget %,d tokens)%n",
                result.maxToolResultChars(), result.maxToolResultTokens());

        output.println();
        output.println("Target config file (not written automatically): " + configPath);
        output.println("Copy the JSON below into this file. It preserves current calibration reserves and replaces both runtime limits:");
        output.println(updatedConfiguration.toJson());
        output.println();
        output.println("Environment overrides (PowerShell):");
        output.printf(Locale.ROOT, "$env:HARNESS_MAX_REQUEST_CONTEXT_CHARS=\"%d\"%n", result.maxRequestContextChars());
        output.printf(Locale.ROOT, "$env:HARNESS_MAX_TOOL_RESULT_CHARS=\"%d\"%n", result.maxToolResultChars());
        output.println();
        output.println("No model generation was performed. Harness interactive startup and persistence were not initialized.");
        output.println("Note: the configured output reserve is used for budgeting; this command does not change PolyStrata's generation limit.");
    }

    private static int configuredContextWindow(Map<String, String> environment) {
        String value = environment.get(CONTEXT_WINDOW_ENV);
        if (value == null || value.isBlank()) {
            return 0;
        }
        try {
            int parsed = Integer.parseInt(value.trim());
            if (parsed <= 0) {
                throw new IllegalArgumentException(CONTEXT_WINDOW_ENV + " must be greater than zero");
            }
            return parsed;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(CONTEXT_WINDOW_ENV + " must be a positive integer", exception);
        }
    }

    private static String resolveApiKey(String environmentVariable, Map<String, String> environment) {
        if (environmentVariable == null || environmentVariable.isBlank()) {
            return null;
        }
        String value = environment.get(environmentVariable);
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** Keeps endpoint derivation details out of the report's main flow. */
    private static final class PolyStrataTokenCounterEndpoint {
        private static String describe(java.net.URI chatEndpoint) {
            String path = chatEndpoint.getPath();
            String suffix = "/v1/chat/completions";
            if (path.endsWith(suffix)) {
                return chatEndpoint.getScheme() + "://" + chatEndpoint.getAuthority()
                        + path.substring(0, path.length() - suffix.length()) + "/v1/messages/count_tokens";
            }
            return "derived from " + chatEndpoint;
        }
    }
}
