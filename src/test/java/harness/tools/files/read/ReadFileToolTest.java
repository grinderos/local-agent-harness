package harness.tools.files.read;

import harness.workspace.WorkspacePathResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ReadFileToolTest {

    private static final int MAX_FILE_SIZE = 128 * 1024;

    @TempDir
    Path tempDir;

    private Path workspace;
    private ReadFileTool tool;

    @BeforeEach
    void setUp() throws IOException {
        workspace = Files.createDirectory(tempDir.resolve("workspace"));

        WorkspacePathResolver pathResolver = new WorkspacePathResolver(workspace);

        tool = new ReadFileTool(pathResolver);
    }

    @Test
    void shouldReadUtf8File() throws IOException {
        // Arrange
        String expectedContent = "Привет, мир! Hello, world.";
        Path file = workspace.resolve("test.txt");
        Files.writeString(file, expectedContent);

        // Act
        String result = tool.execute(Map.of("path", "test.txt"));

        // Assert
        assertEquals(expectedContent, result);
    }

    @Test
    void shouldReturnEmptyFileMessage() throws IOException {
        // Arrange
        Path file = workspace.resolve("empty.txt");
        Files.createFile(file);

        // Act
        String result = tool.execute(Map.of("path", "empty.txt"));

        // Assert
        assertEquals("(File is empty)", result);
    }

    @Test
    void shouldRejectFileLargerThanLimit() throws IOException {
        // Arrange
        Path file = workspace.resolve("large.txt");
        Files.write(file, new byte[MAX_FILE_SIZE + 1]);

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("path", "large.txt"))
        );
    }

    @Test
    void shouldRejectInvalidUtf8File() throws IOException {
        // Arrange
        Path file = workspace.resolve("invalid.txt");

        // Некорректная UTF-8-последовательность.
        Files.write(file, new byte[]{(byte) 0xC3, (byte) 0x28});

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("path", "invalid.txt"))
        );
    }

    @Test
    void shouldRejectBinaryFile() throws IOException {
        // Arrange
        Path file = workspace.resolve("binary.bin");

        Files.write(file, new byte[]{0x41, 0x42, 0x00, 0x43});

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("path", "binary.bin"))
        );
    }

    @Test
    void shouldRejectDirectoryInsteadOfFile() throws IOException {
        // Arrange
        Files.createDirectory(workspace.resolve("directory"));

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("path", "directory"))
        );
    }

    @Test
    void shouldRejectFileOutsideWorkspace() throws IOException {
        // Arrange
        Path outsideFile = tempDir.resolve("outside.txt");
        Files.writeString(outsideFile, "Secret content");

        // Act & Assert
        assertThrows(
                SecurityException.class,
                () -> tool.execute(Map.of("path", outsideFile.toString()))
        );
    }

    @Test
    void shouldRejectNonExistingFile() {
        // Act & Assert
        assertThrows(
                UncheckedIOException.class,
                () -> tool.execute(Map.of("path", "missing.txt"))
        );
    }

    @Test
    void shouldRejectBlankPath() {
        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("path", " "))
        );
    }

    @Test
    void shouldRejectMissingPathArgument() {
        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of())
        );
    }
}
