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

class GitDiffToolTest {

    @TempDir
    Path tempDir;

    private StubCommandExecutor commandExecutor;
    private GitDiffTool tool;

    @BeforeEach
    void setUp() {
        WorkspacePathResolver pathResolver = new WorkspacePathResolver(tempDir);
        commandExecutor = new StubCommandExecutor("");
        tool = new GitDiffTool(pathResolver, commandExecutor);
    }

    @Test
    void shouldReturnUnstagedAndStagedDiffs() {
        // Arrange
        commandExecutor.setResults(
                new CommandExecutor.Result(
                        0,
                        """
                        diff --git a/src/main/java/App.java b/src/main/java/App.java
                        --- a/src/main/java/App.java
                        +++ b/src/main/java/App.java
                        @@ -1 +1 @@
                        -oldValue
                        +newValue
                        """,
                        false,
                        false
                ),
                new CommandExecutor.Result(
                        0,
                        """
                        diff --git a/src/main/java/Service.java b/src/main/java/Service.java
                        --- a/src/main/java/Service.java
                        +++ b/src/main/java/Service.java
                        @@ -1 +1 @@
                        -oldService
                        +newService
                        """,
                        false,
                        false
                )
        );

        // Act
        String result = tool.execute(Map.of());

        // Assert
        assertTrue(result.contains("UNSTAGED CHANGES"));
        assertTrue(result.contains("STAGED CHANGES"));

        assertTrue(result.contains("App.java"));
        assertTrue(result.contains("oldValue"));
        assertTrue(result.contains("newValue"));

        assertTrue(result.contains("Service.java"));
        assertTrue(result.contains("oldService"));
        assertTrue(result.contains("newService"));

        assertEquals(
                List.of(
                        List.of(
                                "git",
                                "diff",
                                "--no-ext-diff",
                                "--no-textconv",
                                "--no-color",
                                "--"
                        ),
                        List.of(
                                "git",
                                "diff",
                                "--cached",
                                "--no-ext-diff",
                                "--no-textconv",
                                "--no-color",
                                "--"
                        )
                ),
                commandExecutor.getCommands()
        );

        assertEquals(tempDir, commandExecutor.getWorkingDirectory());
        assertEquals(Duration.ofSeconds(30), commandExecutor.getTimeout());
        assertEquals(2, commandExecutor.getCalls());
    }

    @Test
    void shouldReportNoChanges() {
        // Arrange
        commandExecutor.setResults(
                new CommandExecutor.Result(0, "", false, false),
                new CommandExecutor.Result(0, "", false, false)
        );

        // Act
        String result = tool.execute(Map.of());

        // Assert
        assertTrue(result.contains("UNSTAGED CHANGES"));
        assertTrue(result.contains("STAGED CHANGES"));

        assertEquals(2, countOccurrences(result, "(No changes)"));
    }

    @Test
    void shouldReportUnstagedDiffFailure() {
        // Arrange
        commandExecutor.setResults(
                new CommandExecutor.Result(
                        129,
                        "fatal: bad revision",
                        false,
                        false
                ),
                new CommandExecutor.Result(0, "", false, false)
        );

        // Act
        String result = tool.execute(Map.of());

        // Assert
        assertTrue(result.contains("Status: FAILED"));
        assertTrue(result.contains("Exit code: 129"));
        assertTrue(result.contains("fatal: bad revision"));

        // Вторая команда всё равно должна быть выполнена.
        assertEquals(2, commandExecutor.getCalls());
    }

    @Test
    void shouldReportTimeout() {
        // Arrange
        commandExecutor.setResults(
                new CommandExecutor.Result(-1, "Git process started", true, false),
                new CommandExecutor.Result(0, "", false, false)
        );

        // Act
        String result = tool.execute(Map.of());

        // Assert
        assertTrue(result.contains("TIMEOUT"));
        assertTrue(result.contains("30 seconds"));
    }

    @Test
    void shouldReportTruncatedOutput() {
        // Arrange
        commandExecutor.setResults(
                new CommandExecutor.Result(0, "Git diff output", false, true),
                new CommandExecutor.Result(0, "", false, false)
        );

        // Act
        String result = tool.execute(Map.of());

        // Assert
        assertTrue(result.contains("Output was truncated"));
    }

    @Test
    void shouldRejectUnexpectedArguments() {
        // Act & Assert
        assertThrows(IllegalArgumentException.class, () -> tool.execute(Map.of("path", "src")));
        assertEquals(0, commandExecutor.getCalls());
    }

    @Test
    void shouldHandleNullArguments() {
        // Arrange
        commandExecutor.setResults(
                new CommandExecutor.Result(0, "", false, false),
                new CommandExecutor.Result(0, "", false, false)
        );

        // Act
        String result = tool.execute(null);

        // Assert
        assertTrue(result.contains("Git diff finished"));
        assertEquals(2, commandExecutor.getCalls());
    }

    private int countOccurrences(String text, String fragment) {
        int count = 0;
        int index = 0;

        while ((index = text.indexOf(fragment, index)) != -1) {
            count++;
            index += fragment.length();
        }
        return count;
    }
}
