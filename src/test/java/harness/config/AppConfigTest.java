package harness.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AppConfigTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void shouldLoadPolyStrataDefaultsWhenEnvironmentIsEmpty() {
        AppConfig config = AppConfig.fromEnvironment(Map.of(), Path.of("test-workspace"));

        assertEquals(ModelProvider.POLYSTRATA, config.defaultModelSettings().provider());
        assertEquals(ModelProvider.POLYSTRATA.defaultModel(), config.defaultModelSettings().model());
        assertEquals("POLYSTRATA_API_KEY", config.defaultModelSettings().apiKeyEnvironmentVariable());
        assertEquals(Path.of("test-workspace").toAbsolutePath().normalize(), config.defaultWorkspace());
        assertEquals(50, config.maxAgentIterations());
        assertEquals(
                Path.of(System.getProperty("user.home")).resolve(".local-agent-harness").toAbsolutePath().normalize(),
                config.dataDirectory()
        );
    }

    @Test
    void shouldApplyEnvironmentOverridesWithoutStoringTheSecret() {
        AppConfig config = AppConfig.fromEnvironment(Map.of(
                "HARNESS_PROVIDER", "ollama",
                "HARNESS_ENDPOINT", "http://localhost:11434/api/chat",
                "HARNESS_MODEL", "custom-local-model",
                "HARNESS_API_KEY_ENV", "",
                "HARNESS_WORKSPACE", "F:/work/order-service",
                "HARNESS_MAX_AGENT_ITERATIONS", "12",
                "HARNESS_REQUEST_TIMEOUT_SECONDS", "180"
        ), Path.of("ignored"));

        assertEquals(ModelProvider.OLLAMA, config.defaultModelSettings().provider());
        assertEquals("custom-local-model", config.defaultModelSettings().model());
        assertNull(config.defaultModelSettings().apiKeyEnvironmentVariable());
        assertEquals(Path.of("F:/work/order-service").toAbsolutePath().normalize(), config.defaultWorkspace());
        assertEquals(12, config.maxAgentIterations());
        assertEquals(180, config.defaultModelSettings().requestTimeout().toSeconds());
    }

    @Test
    void shouldResolveConfiguredRelativeDataDirectoryAgainstWorkingDirectory() {
        AppConfig config = AppConfig.fromEnvironment(Map.of(
                AppConfig.DATA_DIRECTORY_ENV, "harness-data"
        ), temporaryDirectory);

        assertEquals(temporaryDirectory.resolve("harness-data").toAbsolutePath().normalize(), config.dataDirectory());
    }

    @Test
    void shouldUseConfiguredAbsoluteDataDirectory() {
        Path dataDirectory = temporaryDirectory.resolve("persistent-data");
        AppConfig config = AppConfig.fromEnvironment(Map.of(
                AppConfig.DATA_DIRECTORY_ENV, dataDirectory.toString()
        ), Path.of("ignored"));

        assertEquals(dataDirectory.toAbsolutePath().normalize(), config.dataDirectory());
    }

    @Test
    void shouldRejectNonPositiveAgentIterationLimit() {
        assertThrows(IllegalArgumentException.class, () -> AppConfig.fromEnvironment(
                Map.of("HARNESS_MAX_AGENT_ITERATIONS", "0"),
                Path.of("workspace")
        ));
    }
}
