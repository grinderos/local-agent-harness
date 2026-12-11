package harness.tools.git;

import harness.common.StubCommandExecutor;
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

class GitStatusToolTest {

    @TempDir
    Path tempDir;

    private StubCommandExecutor commandExecutor;
    private GitStatusTool tool;

    @BeforeEach
    void setUp() {
        WorkspacePathResolver pathResolver = new WorkspacePathResolver(tempDir);
        commandExecutor = new StubCommandExecutor("## main");
        tool = new GitStatusTool(pathResolver, commandExecutor);
    }

    @Test
    void shouldReturnGitStatus() {
        // Arrange
        commandExecutor.setResult(new CommandExecutor.Result(
                0,
                """
                        ## feature/new-feature
                         M src/main/java/App.java
                        A  src/main/java/Service.java
                        ?? src/test/java/AppTest.java
                        """,
                false,
                false
        ));

        // Act
        String result = tool.execute(Map.of());

        // Assert
        assertTrue(result.contains("Status: SUCCESS"));
        assertTrue(result.contains("feature/new-feature"));
        assertTrue(result.contains("App.java"));
        assertTrue(result.contains("Service.java"));
        assertTrue(result.contains("AppTest.java"));

        assertEquals(
                List.of(
                        "git",
                        "status",
                        "--porcelain=v1",
                        "--branch",
                        "--untracked-files=all"
                ),
                commandExecutor.getCommand()
        );

        assertEquals(tempDir, commandExecutor.getWorkingDirectory());
        assertEquals(Duration.ofSeconds(30), commandExecutor.getTimeout());
        assertEquals(1, commandExecutor.getCalls());
    }

    @Test
    void shouldReturnFailureWhenGitFails() {
        // Arrange
        commandExecutor.setResult(new CommandExecutor.Result(
                128,
                "fatal: not a git repository",
                false,
                false
        ));

        // Act
        String result = tool.execute(Map.of());

        // Assert
        assertTrue(result.contains("Status: FAILED"));
        assertTrue(result.contains("Exit code: 128"));
        assertTrue(result.contains("not a git repository"));
    }

    @Test
    void shouldReportTimeout() {
        // Arrange
        commandExecutor.setResult(new CommandExecutor.Result(
                -1,
                "Git process started",
                true,
                false
        ));

        // Act
        String result = tool.execute(Map.of());

        // Assert
        assertTrue(result.contains("TIMEOUT"));
        assertTrue(result.contains("30 seconds"));
    }

    @Test
    void shouldReportTruncatedOutput() {
        // Arrange
        commandExecutor.setResult(new CommandExecutor.Result(
                0,
                "Git status output",
                false,
                true
        ));

        // Act
        String result = tool.execute(Map.of());

        // Assert
        assertTrue(result.contains("Output was truncated"));
    }

    @Test
    void shouldRejectUnexpectedArguments() {
        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("path", "src"))
        );

        assertEquals(0, commandExecutor.getCalls());
    }

    @Test
    void shouldHandleNullArguments() {
        // Arrange
        commandExecutor.setResult(new CommandExecutor.Result(
                0,
                "## main",
                false,
                false
        ));

        // Act
        String result = tool.execute(null);

        // Assert
        assertTrue(result.contains("Status: SUCCESS"));
        assertEquals(1, commandExecutor.getCalls());
    }
}
