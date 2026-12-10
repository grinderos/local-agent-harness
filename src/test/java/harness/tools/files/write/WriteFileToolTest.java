
package harness.tools.files.write;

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

class WriteFileToolTest {

    private static final int MAX_CONTENT_SIZE_BYTES = 1024 * 1024;

    @TempDir
    Path tempDir;

    private Path workspace;
    private WriteFileTool tool;

    @BeforeEach
    void setUp() throws IOException {
        workspace = Files.createDirectory(tempDir.resolve("workspace"));

        WorkspacePathResolver pathResolver =
                new WorkspacePathResolver(workspace);

        tool = new WriteFileTool(pathResolver);
    }

    @Test
    void shouldOverwriteExistingFile() throws IOException {
        // Arrange
        Path file = workspace.resolve("existing.txt");
        Files.writeString(file, "Original content");

        String newContent = "Новое содержимое файла";

        // Act
        String result = write("existing.txt", newContent);

        // Assert
        assertEquals(newContent, Files.readString(file));
        assertTrue(result.contains("existing.txt"));
    }

    @Test
    void shouldAllowWritingEmptyContent() throws IOException {
        // Arrange
        Path file = workspace.resolve("existing.txt");
        Files.writeString(file, "Original content");

        // Act
        write("existing.txt", "");

        // Assert
        assertEquals(0, Files.size(file));
        assertEquals("", Files.readString(file));
    }

    @Test
    void shouldWriteFileInsideNestedDirectory() throws IOException {
        // Arrange
        Path directory = Files.createDirectories(
                workspace.resolve("src/main/java")
        );

        Path file = Files.writeString(
                directory.resolve("Example.java"),
                "class OldClass {}"
        );

        // Act
        write("src/main/java/Example.java", "class NewClass {}");

        // Assert
        assertEquals("class NewClass {}", Files.readString(file));
    }

    @Test
    void shouldRejectNonExistingFileWithoutCreatingIt() {
        // Act & Assert
        assertThrows(
                UncheckedIOException.class,
                () -> write("missing.txt", "content")
        );

        assertFalse(Files.exists(workspace.resolve("missing.txt")));
    }

    @Test
    void shouldRejectDirectoryInsteadOfFile() throws IOException {
        // Arrange
        Files.createDirectory(workspace.resolve("directory"));

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> write("directory", "content")
        );
    }

    @Test
    void shouldRejectFileOutsideWorkspace() throws IOException {
        // Arrange
        Path outsideFile = tempDir.resolve("outside.txt");
        Files.writeString(outsideFile, "Original content");

        // Act & Assert
        assertThrows(
                SecurityException.class,
                () -> write(outsideFile.toString(), "New content")
        );

        assertEquals("Original content", Files.readString(outsideFile));
    }

    @Test
    void shouldRejectInvalidArguments() throws IOException {
        // Arrange
        Path file = Files.writeString(
                workspace.resolve("existing.txt"),
                "Original content"
        );

        // Missing path
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("content", "New content"))
        );

        // Missing content
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("path", "existing.txt"))
        );

        // Blank path
        assertThrows(
                IllegalArgumentException.class,
                () -> write(" ", "New content")
        );

        // Invalid content type
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of(
                        "path", "existing.txt",
                        "content", 123
                ))
        );

        // Null arguments
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(null)
        );

        // Проверяем, что некорректные аргументы не изменили файл.
        assertEquals("Original content", Files.readString(file));
    }

    @Test
    void shouldRejectBinaryContentWithoutChangingFile() throws IOException {
        // Arrange
        Path file = workspace.resolve("existing.txt");
        Files.writeString(file, "Original content");

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> write("existing.txt", "text\u0000content")
        );

        assertEquals("Original content", Files.readString(file));
    }

    @Test
    void shouldRejectContentLargerThanLimitWithoutChangingFile()
            throws IOException {
        // Arrange
        Path file = workspace.resolve("existing.txt");
        Files.writeString(file, "Original content");

        String content = "a".repeat(MAX_CONTENT_SIZE_BYTES + 1);

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> write("existing.txt", content)
        );

        assertEquals("Original content", Files.readString(file));
    }

    private String write(String path, String content) {
        return tool.execute(Map.of(
                "path", path,
                "content", content
        ));
    }
}
