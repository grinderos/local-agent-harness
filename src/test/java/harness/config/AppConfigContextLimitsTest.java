package harness.config;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AppConfigContextLimitsTest {

    @Test
    void shouldUseSafeDefaultContextLimits() {
        AppConfig config = AppConfig.fromEnvironment(Map.of(), Path.of("workspace"));

        assertEquals(110_000, config.maxRequestContextChars());
        assertEquals(15_000, config.maxToolResultChars());
    }

    @Test
    void shouldReadContextLimitsFromEnvironment() {
        AppConfig config = AppConfig.fromEnvironment(Map.of(
                "HARNESS_MAX_REQUEST_CONTEXT_CHARS", "50000",
                "HARNESS_MAX_TOOL_RESULT_CHARS", "8000"
        ), Path.of("workspace"));

        assertEquals(50_000, config.maxRequestContextChars());
        assertEquals(8_000, config.maxToolResultChars());
    }

    @Test
    void shouldRejectInvalidContextLimitCombinations() {
        assertThrows(IllegalArgumentException.class, () -> AppConfig.fromEnvironment(Map.of(
                "HARNESS_MAX_REQUEST_CONTEXT_CHARS", "1000"
        ), Path.of("workspace")));

        assertThrows(IllegalArgumentException.class, () -> AppConfig.fromEnvironment(Map.of(
                "HARNESS_MAX_REQUEST_CONTEXT_CHARS", "5000",
                "HARNESS_MAX_TOOL_RESULT_CHARS", "6000"
        ), Path.of("workspace")));
    }
}
