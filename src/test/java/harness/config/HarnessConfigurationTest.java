package harness.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class HarnessConfigurationTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void shouldUseDefaultsWhenConfigFileDoesNotExist() throws Exception {
        HarnessConfiguration configuration = HarnessConfiguration.load(temporaryDirectory.resolve("missing.json"));

        assertEquals(1, configuration.schemaVersion());
        assertEquals(100_000, configuration.context().maxRequestContextChars());
        assertEquals(12_000, configuration.context().maxToolResultChars());
        assertEquals(8_192, configuration.calibration().maxOutputTokens());
        assertEquals(1.15, configuration.calibration().safetyFactor());
    }

    @Test
    void shouldReadContextAndCalibrationSettings() throws Exception {
        Path configFile = temporaryDirectory.resolve("config.json");
        Files.writeString(configFile, """
                {
                  "schemaVersion": 1,
                  "context": {
                    "maxRequestContextChars": 320000,
                    "maxToolResultChars": 14000
                  },
                  "calibration": {
                    "provider": "polystrata",
                    "model": "qwen4-35b-a3b-ud-q4_k_xl",
                    "maxOutputTokens": 4096,
                    "safetyMarginTokens": 6144,
                    "maxToolResultTokens": 2048,
                    "safetyFactor": 1.2,
                    "lastContextWindowTokens": 131072,
                    "averageTokensPerCharacter": 0.24,
                    "recommendedTokensPerCharacter": 0.31
                  }
                }
                """);

        HarnessConfiguration configuration = HarnessConfiguration.load(configFile);

        assertEquals(320_000, configuration.context().maxRequestContextChars());
        assertEquals(14_000, configuration.context().maxToolResultChars());
        assertEquals("polystrata", configuration.calibration().provider());
        assertEquals("qwen4-35b-a3b-ud-q4_k_xl", configuration.calibration().model());
        assertEquals(4_096, configuration.calibration().maxOutputTokens());
        assertEquals(0.31, configuration.calibration().recommendedTokensPerCharacter());
    }

    @Test
    void shouldRejectUnsupportedSchemaVersionAndInvalidLimits() throws Exception {
        Path configFile = temporaryDirectory.resolve("config.json");
        Files.writeString(configFile, "{\"schemaVersion\":2}");
        assertThrows(java.io.IOException.class, () -> HarnessConfiguration.load(configFile));

        Files.writeString(configFile, """
                {"schemaVersion":1,"context":{"maxRequestContextChars":1000,"maxToolResultChars":12000}}
                """);
        assertThrows(java.io.IOException.class, () -> HarnessConfiguration.load(configFile));
    }

    @Test
    void shouldResolveDefaultAndExplicitConfigPaths() {
        Path dataDirectory = temporaryDirectory.resolve("data");
        Path workingDirectory = temporaryDirectory.resolve("workspace");

        assertEquals(dataDirectory.resolve("config.json").toAbsolutePath().normalize(),
                HarnessConfiguration.resolvePath(Map.of(), workingDirectory, dataDirectory));
        assertEquals(workingDirectory.resolve("custom.json").toAbsolutePath().normalize(),
                HarnessConfiguration.resolvePath(Map.of("HARNESS_CONFIG_FILE", "custom.json"),
                        workingDirectory, dataDirectory));
    }
}
