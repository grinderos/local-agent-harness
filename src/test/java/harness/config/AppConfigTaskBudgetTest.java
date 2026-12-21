package harness.config;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AppConfigTaskBudgetTest {

    @Test
    void shouldUseTaskBudgetDefaultsAndReadEnvironmentOverrides() {
        AppConfig defaults = AppConfig.fromEnvironment(Map.of(), Path.of("workspace"));
        assertEquals(1_800, defaults.maxTaskDurationSeconds());
        assertEquals(100, defaults.maxTaskToolCalls());
        assertEquals(2, defaults.maxIdenticalToolCalls());

        AppConfig configured = AppConfig.fromEnvironment(Map.of(
                "HARNESS_MAX_TASK_DURATION_SECONDS", "600",
                "HARNESS_MAX_TASK_TOOL_CALLS", "40",
                "HARNESS_MAX_IDENTICAL_TOOL_CALLS", "3"
        ), Path.of("workspace"));
        assertEquals(600, configured.maxTaskDurationSeconds());
        assertEquals(40, configured.maxTaskToolCalls());
        assertEquals(3, configured.maxIdenticalToolCalls());
    }

    @Test
    void shouldRejectNonPositiveTaskBudgetValuesAndAllowIndependentLoopLimit() {
        assertThrows(IllegalArgumentException.class, () -> AppConfig.fromEnvironment(Map.of(
                "HARNESS_MAX_TASK_DURATION_SECONDS", "0"
        ), Path.of("workspace")));

        assertThrows(IllegalArgumentException.class, () -> AppConfig.fromEnvironment(Map.of(
                "HARNESS_MAX_IDENTICAL_TOOL_CALLS", "0"
        ), Path.of("workspace")));

        AppConfig config = AppConfig.fromEnvironment(Map.of(
                "HARNESS_MAX_TASK_TOOL_CALLS", "1",
                "HARNESS_MAX_IDENTICAL_TOOL_CALLS", "2"
        ), Path.of("workspace"));
        assertEquals(1, config.maxTaskToolCalls());
        assertEquals(2, config.maxIdenticalToolCalls());
    }
}
