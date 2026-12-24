package harness.config;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;

/**
 * User-editable, non-secret application settings. The file is intentionally small and versioned;
 * additional GUI settings can be added in later stages without moving secrets into it.
 */
public record HarnessConfiguration(
        int schemaVersion,
        Context context,
        Calibration calibration
) {

    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final String FILE_NAME = "config.json";
    public static final String CONFIG_FILE_ENV = "HARNESS_CONFIG_FILE";

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    public HarnessConfiguration {
        if (schemaVersion != CURRENT_SCHEMA_VERSION) {
            throw new IllegalArgumentException("Unsupported Harness configuration schema version: " + schemaVersion);
        }
        Objects.requireNonNull(context, "Context configuration must not be null");
        Objects.requireNonNull(calibration, "Calibration configuration must not be null");
    }

    public static HarnessConfiguration defaults() {
        return new HarnessConfiguration(
                CURRENT_SCHEMA_VERSION,
                new Context(100_000, 12_000),
                new Calibration("", "", 8_192, 8_192, 4_096, 1.15, 0, 0.0, 0.0)
        );
    }

    /**
     * Loads the settings file. A missing file means defaults; malformed or future-version files fail fast.
     */
    public static HarnessConfiguration load(Path path) throws IOException {
        Objects.requireNonNull(path, "Configuration path must not be null");
        if (!Files.exists(path)) {
            return defaults();
        }
        if (!Files.isRegularFile(path)) {
            throw new IOException("Harness configuration path is not a regular file: " + path);
        }

        JsonNode root = OBJECT_MAPPER.readTree(Files.readString(path));
        if (root == null || !root.isObject()) {
            throw new IOException("Harness configuration must contain a JSON object: " + path);
        }

        try {
            int schemaVersion = integer(root, "schemaVersion", -1);
            if (schemaVersion != CURRENT_SCHEMA_VERSION) {
                throw new IOException("Unsupported Harness configuration schema version " + schemaVersion
                        + " in " + path + "; supported version is " + CURRENT_SCHEMA_VERSION);
            }

            HarnessConfiguration defaults = defaults();
            JsonNode contextNode = root.path("context");
            JsonNode calibrationNode = root.path("calibration");
            if (!contextNode.isMissingNode() && !contextNode.isNull() && !contextNode.isObject()) {
                throw new IOException("Configuration section 'context' must be a JSON object in " + path);
            }
            if (!calibrationNode.isMissingNode() && !calibrationNode.isNull() && !calibrationNode.isObject()) {
                throw new IOException("Configuration section 'calibration' must be a JSON object in " + path);
            }
            Context context = new Context(
                    integer(contextNode, "maxRequestContextChars", defaults.context().maxRequestContextChars()),
                    integer(contextNode, "maxToolResultChars", defaults.context().maxToolResultChars())
            );

            Calibration calibration = new Calibration(
                    string(calibrationNode, "provider", defaults.calibration().provider()),
                    string(calibrationNode, "model", defaults.calibration().model()),
                    integer(calibrationNode, "maxOutputTokens", defaults.calibration().maxOutputTokens()),
                    integer(calibrationNode, "safetyMarginTokens", defaults.calibration().safetyMarginTokens()),
                    integer(calibrationNode, "maxToolResultTokens", defaults.calibration().maxToolResultTokens()),
                    decimal(calibrationNode, "safetyFactor", defaults.calibration().safetyFactor()),
                    integer(calibrationNode, "lastContextWindowTokens", defaults.calibration().lastContextWindowTokens()),
                    decimal(calibrationNode, "averageTokensPerCharacter", defaults.calibration().averageTokensPerCharacter()),
                    decimal(calibrationNode, "recommendedTokensPerCharacter", defaults.calibration().recommendedTokensPerCharacter())
            );
            return new HarnessConfiguration(schemaVersion, context, calibration);
        } catch (IllegalArgumentException exception) {
            throw new IOException("Invalid Harness configuration in " + path + ": " + exception.getMessage(), exception);
        }
    }

    public static Path resolvePath(Map<String, String> environment, Path workingDirectory, Path dataDirectory) {
        Objects.requireNonNull(environment, "Environment must not be null");
        Objects.requireNonNull(workingDirectory, "Working directory must not be null");
        Objects.requireNonNull(dataDirectory, "Data directory must not be null");

        String configuredPath = environment.get(CONFIG_FILE_ENV);
        Path result = configuredPath == null || configuredPath.isBlank()
                ? dataDirectory.resolve(FILE_NAME)
                : Path.of(configuredPath.trim());
        if (!result.isAbsolute()) {
            result = workingDirectory.resolve(result);
        }
        return result.toAbsolutePath().normalize();
    }

    public HarnessConfiguration withCalibrationResult(
            String provider,
            String model,
            int contextWindowTokens,
            double averageTokensPerCharacter,
            double recommendedTokensPerCharacter,
            int maxRequestContextChars,
            int maxToolResultChars
    ) {
        return new HarnessConfiguration(
                schemaVersion,
                new Context(maxRequestContextChars, maxToolResultChars),
                new Calibration(
                        provider,
                        model,
                        calibration.maxOutputTokens(),
                        calibration.safetyMarginTokens(),
                        calibration.maxToolResultTokens(),
                        calibration.safetyFactor(),
                        contextWindowTokens,
                        averageTokensPerCharacter,
                        recommendedTokensPerCharacter
                )
        );
    }

    public String toJson() throws JsonProcessingException {
        return OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(this);
    }

    private static int integer(JsonNode parent, String name, int defaultValue) {
        JsonNode value = parent == null ? null : parent.get(name);
        if (value == null || value.isNull()) {
            return defaultValue;
        }
        if (!value.canConvertToInt()) {
            throw new IllegalArgumentException("Configuration field '" + name + "' must be an integer");
        }
        return value.intValue();
    }

    private static String string(JsonNode parent, String name, String defaultValue) {
        JsonNode value = parent == null ? null : parent.get(name);
        if (value == null || value.isNull()) {
            return defaultValue;
        }
        if (!value.isTextual()) {
            throw new IllegalArgumentException("Configuration field '" + name + "' must be a string");
        }
        return value.asText().trim();
    }

    private static double decimal(JsonNode parent, String name, double defaultValue) {
        JsonNode value = parent == null ? null : parent.get(name);
        if (value == null || value.isNull()) {
            return defaultValue;
        }
        if (!value.isNumber()) {
            throw new IllegalArgumentException("Configuration field '" + name + "' must be a number");
        }
        return value.doubleValue();
    }

    public record Context(int maxRequestContextChars, int maxToolResultChars) {
        public Context {
            if (maxRequestContextChars < 1_024) {
                throw new IllegalArgumentException("maxRequestContextChars must be at least 1024");
            }
            if (maxToolResultChars < 128 || maxToolResultChars > maxRequestContextChars) {
                throw new IllegalArgumentException(
                        "maxToolResultChars must be at least 128 and no greater than maxRequestContextChars");
            }
        }
    }

    public record Calibration(
            String provider,
            String model,
            int maxOutputTokens,
            int safetyMarginTokens,
            int maxToolResultTokens,
            double safetyFactor,
            int lastContextWindowTokens,
            double averageTokensPerCharacter,
            double recommendedTokensPerCharacter
    ) {
        public Calibration {
            provider = provider == null ? "" : provider.trim();
            model = model == null ? "" : model.trim();
            if (maxOutputTokens <= 0 || safetyMarginTokens <= 0 || maxToolResultTokens <= 0) {
                throw new IllegalArgumentException("Calibration token reserves must be greater than zero");
            }
            if (!Double.isFinite(safetyFactor) || safetyFactor < 1.0 || safetyFactor > 3.0) {
                throw new IllegalArgumentException("safetyFactor must be between 1.0 and 3.0");
            }
            if (lastContextWindowTokens < 0) {
                throw new IllegalArgumentException("lastContextWindowTokens must not be negative");
            }
            if (lastContextWindowTokens > 0 && (provider.isEmpty() || model.isEmpty())) {
                throw new IllegalArgumentException("A completed calibration must identify its provider and model");
            }
            if (!Double.isFinite(averageTokensPerCharacter) || averageTokensPerCharacter < 0.0
                    || !Double.isFinite(recommendedTokensPerCharacter) || recommendedTokensPerCharacter < 0.0) {
                throw new IllegalArgumentException("Calibrated token/character ratios must be finite and non-negative");
            }
        }
    }
}
