package harness.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AppConfigFileLoadingTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void shouldLoadContextLimitsFromConfigFile() throws Exception {
        Path dataDirectory = temporaryDirectory.resolve("data");
        Files.createDirectories(dataDirectory);
        Files.writeString(dataDirectory.resolve("config.json"), """
                {"schemaVersion":1,"context":{"maxRequestContextChars":280000,"maxToolResultChars":16000}}
                """);

        AppConfig config = AppConfig.load(Map.of("HARNESS_DATA_DIR", dataDirectory.toString()), temporaryDirectory);

        assertEquals(280_000, config.maxRequestContextChars());
        assertEquals(16_000, config.maxToolResultChars());
    }

    @Test
    void environmentVariablesShouldOverrideConfigFile() throws Exception {
        Path dataDirectory = temporaryDirectory.resolve("data");
        Files.createDirectories(dataDirectory);
        Files.writeString(dataDirectory.resolve("config.json"), """
                {"schemaVersion":1,"context":{"maxRequestContextChars":280000,"maxToolResultChars":16000}}
                """);

        AppConfig config = AppConfig.load(Map.of(
                "HARNESS_DATA_DIR", dataDirectory.toString(),
                "HARNESS_MAX_REQUEST_CONTEXT_CHARS", "180000",
                "HARNESS_MAX_TOOL_RESULT_CHARS", "9000"
        ), temporaryDirectory);

        assertEquals(180_000, config.maxRequestContextChars());
        assertEquals(9_000, config.maxToolResultChars());
    }
}
