package harness.tools.building;

import harness.execution.CommandExecutor;
import harness.workspace.WorkspacePathResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MavenToolTest {

    @TempDir
    Path tempDir;

    private StubCommandExecutor commandExecutor;
    private MavenTool tool;

    @BeforeEach
    void setUp() {
        WorkspacePathResolver pathResolver =
                new WorkspacePathResolver(tempDir);

        commandExecutor = new StubCommandExecutor();

        tool = new MavenTool(pathResolver, commandExecutor);
    }

    @Test
    void shouldRunCompileAndReturnSuccess() {
        // Arrange
        commandExecutor.result = new CommandExecutor.Result(
                0,
                "[INFO] BUILD SUCCESS",
                false,
                false
        );

        // Act
        String result = tool.execute(Map.of("goal", "compile"));

        // Assert
        assertTrue(result.contains("BUILD SUCCESS"));
        assertTrue(result.contains("[INFO] BUILD SUCCESS"));
        assertTrue(String.join(" ", commandExecutor.command).contains("compile"));

        assertEquals(tempDir, commandExecutor.workingDirectory);
        assertEquals(Duration.ofSeconds(300), commandExecutor.timeout);
        assertEquals(1, commandExecutor.calls);
    }

    @Test
    void shouldRunSpecificTestClass() {
        // Arrange
        String testClass =
                "store.order.service.business.PaymentServiceImplTest";

        commandExecutor.result = new CommandExecutor.Result(
                0,
                "Tests run: 1, Failures: 0",
                false,
                false
        );

        // Act
        String result = tool.execute(Map.of(
                "goal", "test",
                "test_class", testClass
        ));

        // Assert
        assertTrue(result.contains("BUILD SUCCESS"));

        assertTrue(
                String.join(" ", commandExecutor.command)
                        .contains("-Dtest=" + testClass)
        );

        assertTrue(
                String.join(" ", commandExecutor.command).contains("test")
        );
    }

    @Test
    void shouldRunCleanBeforeSelectedGoal() {
        // Arrange
        commandExecutor.result = new CommandExecutor.Result(
                0,
                "BUILD SUCCESS",
                false,
                false
        );

        // Act
        tool.execute(Map.of(
                "goal", "test",
                "clean", true
        ));

        // Assert
        String command = String.join(" ", commandExecutor.command);

        assertTrue(command.contains("clean test"));
    }

    @Test
    void shouldReturnFailureOutputWhenMavenFails() {
        // Arrange
        commandExecutor.result = new CommandExecutor.Result(
                1,
                "[ERROR] Compilation failure",
                false,
                false
        );

        // Act
        String result = tool.execute(Map.of("goal", "compile"));

        // Assert
        assertTrue(result.contains("BUILD FAILED"));
        assertTrue(result.contains("Exit code: 1"));
        assertTrue(result.contains("Compilation failure"));
    }

    @Test
    void shouldReportTimeout() {
        // Arrange
        commandExecutor.result = new CommandExecutor.Result(
                -1,
                "Build started...",
                true,
                false
        );

        // Act
        String result = tool.execute(Map.of(
                "goal", "test",
                "timeout_seconds", 30
        ));

        // Assert
        assertTrue(result.contains("TIMEOUT"));
        assertTrue(result.contains("30 seconds"));
    }

    @Test
    void shouldRejectUnsupportedGoal() {
        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("goal", "exec:java"))
        );

        assertEquals(0, commandExecutor.calls);
    }

    @Test
    void shouldRejectInvalidTestClass() {
        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of(
                        "goal", "test",
                        "test_class", "Test; del *"
                ))
        );

        assertEquals(0, commandExecutor.calls);
    }

    @Test
    void shouldRejectTestClassWithNonTestGoal() {
        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of(
                        "goal", "compile",
                        "test_class", "ExampleTest"
                ))
        );

        assertEquals(0, commandExecutor.calls);
    }

    @Test
    void shouldRejectTimeoutOutsideAllowedRange() {
        // Arrange
        List<Integer> invalidTimeouts = List.of(0, 601);

        // Act & Assert
        for (Integer timeout : invalidTimeouts) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> tool.execute(Map.of(
                            "goal", "test",
                            "timeout_seconds", timeout
                    ))
            );
        }

        assertEquals(0, commandExecutor.calls);
    }

    @Test
    void shouldRejectFractionalTimeout() {
        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of(
                        "goal", "test",
                        "timeout_seconds", 1.5
                ))
        );

        assertEquals(0, commandExecutor.calls);
    }

    @Test
    void shouldRejectInvalidCleanArgument() {
        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of(
                        "goal", "test",
                        "clean", "true"
                ))
        );

        assertEquals(0, commandExecutor.calls);
    }

    @Test
    void shouldRejectNullArguments() {
        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(null)
        );

        assertEquals(0, commandExecutor.calls);
    }

    /**
     * Заглушка для изоляции MavenTool от реального Maven.
     */
    private static class StubCommandExecutor implements CommandExecutor {

        private List<String> command;
        private Path workingDirectory;
        private Duration timeout;
        private int calls;

        private CommandExecutor.Result result = new CommandExecutor.Result(0, "BUILD SUCCESS", false, false);

        @Override
        public CommandExecutor.Result execute(List<String> command, Path workingDirectory, Duration timeout) {
            this.command = List.copyOf(command);
            this.workingDirectory = workingDirectory;
            this.timeout = timeout;
            this.calls++;

            return result;
        }
    }
}
