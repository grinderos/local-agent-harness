package harness.execution;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ProcessCommandExecutorTest {

    @TempDir
    Path tempDir;

    private ProcessCommandExecutor executor;

    @BeforeEach
    void setUp() {
        executor = new ProcessCommandExecutor();
    }

    @Test
    void shouldExecuteJavaVersionCommandAndCaptureOutput() throws Exception {
        // Arrange
        boolean windows = System.getProperty("os.name")
                .toLowerCase()
                .contains("win");

        Path javaExecutable = Path.of(
                System.getProperty("java.home"),
                "bin",
                windows ? "java.exe" : "java"
        );

        assertTrue(Files.isRegularFile(javaExecutable));

        // Act
        CommandExecutor.Result result = executor.execute(
                List.of(javaExecutable.toString(), "-version"),
                tempDir,
                Duration.ofSeconds(10)
        );

        // Assert
        assertEquals(0, result.exitCode());
        assertFalse(result.timedOut());
        assertFalse(result.output().isBlank());
        assertTrue(result.output().toLowerCase().contains("version"));
    }

    @Test
    void shouldRejectNonExistingWorkingDirectory() {
        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> executor.execute(
                        List.of("java", "-version"),
                        tempDir.resolve("missing"),
                        Duration.ofSeconds(10)
                )
        );
    }

    @Test
    void shouldRejectZeroTimeout() {
        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> executor.execute(
                        List.of("java", "-version"),
                        tempDir,
                        Duration.ZERO
                )
        );
    }
}
