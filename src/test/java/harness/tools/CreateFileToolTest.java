
package harness.tools;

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

class CreateFileToolTest {

    private static final int MAX_CONTENT_SIZE_BYTES = 1024 * 1024;

    @TempDir
    Path tempDir;

    private Path workspace;
    private CreateFileTool tool;

    @BeforeEach
    void setUp() throws IOException {
        workspace = Files.createDirectory(tempDir.resolve("workspace"));

        WorkspacePathResolver pathResolver =
                new WorkspacePathResolver(workspace);

        tool = new CreateFileTool(pathResolver);
    }

    @Test
    void shouldCreateUtf8File() throws IOException {
        // Arrange
        String content = "Привет, мир! Hello, world.";

        // Act
        String result = create("hello.txt", content);

        // Assert
        assertEquals(content, Files.readString(workspace.resolve("hello.txt")));
        assertTrue(result.contains("hello.txt"));
    }

    @Test
    void shouldCreateEmptyFile() throws IOException {
        // Act
        String result = create("empty.txt", "");

        // Assert
        assertTrue(Files.exists(workspace.resolve("empty.txt")));
        assertEquals(0, Files.size(workspace.resolve("empty.txt")));
        assertTrue(result.contains("empty.txt"));
    }

    @Test
    void shouldCreateFileInsideExistingNestedDirectory() throws IOException {
        // Arrange
        Files.createDirectories(workspace.resolve("src/main/java"));

        // Act
        create("src/main/java/NewClass.java", "class NewClass {}");

        // Assert
        assertTrue(Files.exists(
                workspace.resolve("src/main/java/NewClass.java")
        ));
    }

    @Test
    void shouldRejectExistingFileWithoutOverwriting() throws IOException {
        // Arrange
        Path file = workspace.resolve("existing.txt");
        Files.writeString(file, "Original content");

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> create("existing.txt", "New content")
        );

        assertEquals("Original content", Files.readString(file));
    }

    @Test
    void shouldRejectExistingDirectory() throws IOException {
        // Arrange
        Files.createDirectory(workspace.resolve("directory"));

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> create("directory", "content")
        );
    }

    @Test
    void shouldRejectPathOutsideWorkspace() throws IOException {
        // Arrange
        Path outsideFile = tempDir.resolve("outside.txt");

        // Act & Assert
        assertThrows(
                SecurityException.class,
                () -> create(outsideFile.toString(), "content")
        );

        assertFalse(Files.exists(outsideFile));
    }

    @Test
    void shouldRejectMissingParentDirectory() {
        // Act & Assert
        assertThrows(
                UncheckedIOException.class,
                () -> create("missing/file.txt", "content")
        );
    }

    @Test
    void shouldRejectInvalidArguments() {
        // Missing path
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("content", "content"))
        );

        // Missing content
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("path", "file.txt"))
        );

        // Blank path
        assertThrows(
                IllegalArgumentException.class,
                () -> create(" ", "content")
        );

        // Invalid content type
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of(
                        "path", "file.txt",
                        "content", 123
                ))
        );

        // Null arguments
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(null)
        );
    }

    @Test
    void shouldRejectBinaryContent() {
        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> create("binary.txt", "text\u0000content")
        );

        assertFalse(Files.exists(workspace.resolve("binary.txt")));
    }

    @Test
    void shouldRejectContentLargerThanLimit() {
        // Arrange
        String content = "a".repeat(MAX_CONTENT_SIZE_BYTES + 1);

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> create("large.txt", content)
        );

        assertFalse(Files.exists(workspace.resolve("large.txt")));
    }

    private String create(String path, String content) {
        return tool.execute(Map.of(
                "path", path,
                "content", content
        ));
    }
}
