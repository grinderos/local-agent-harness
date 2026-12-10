package harness.tools.files.read;

import harness.workspace.WorkspacePathResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ListDirectoryToolTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldListFilesAndDirectories() throws IOException {
        // Arrange
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));

        Files.createDirectory(workspace.resolve("src"));
        Files.createFile(workspace.resolve("Main.java"));
        Files.createFile(workspace.resolve("pom.xml"));

        WorkspacePathResolver resolver = new WorkspacePathResolver(workspace);

        ListDirectoryTool tool = new ListDirectoryTool(resolver);

        // Act
        String result = tool.execute(Map.of("path", "."));

        // Assert
        assertTrue(result.contains("[DIR] src"));
        assertTrue(result.contains("[FILE] Main.java"));
        assertTrue(result.contains("[FILE] pom.xml"));
    }

    @Test
    void shouldReturnEmptyDirectoryMessage() throws IOException {
        // Arrange
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));

        Files.createDirectory(workspace.resolve("empty"));

        ListDirectoryTool tool = createTool(workspace);

        // Act
        String result = tool.execute(Map.of("path", "empty"));

        // Assert
        assertTrue(result.contains("(Directory is empty)"));
    }

    @Test
    void shouldRejectFileInsteadOfDirectory() throws IOException {
        // Arrange
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));

        Files.createFile(workspace.resolve("file.txt"));

        ListDirectoryTool tool = createTool(workspace);

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("path", "file.txt"))
        );
    }

    @Test
    void shouldRejectDirectoryOutsideWorkspace() throws IOException {
        // Arrange
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));

        Path outside = Files.createDirectory(tempDir.resolve("outside"));

        ListDirectoryTool tool = createTool(workspace);

        // Act & Assert
        assertThrows(
                SecurityException.class,
                () -> tool.execute(Map.of("path", outside.toString()))
        );
    }

    @Test
    void shouldRejectNonExistingDirectory() throws IOException {
        // Arrange
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));

        ListDirectoryTool tool = createTool(workspace);

        // Act & Assert
        assertThrows(
                UncheckedIOException.class,
                () -> tool.execute(Map.of("path", "missing"))
        );
    }

    @Test
    void shouldRejectBlankPath() throws IOException {
        // Arrange
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));

        ListDirectoryTool tool = createTool(workspace);

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("path", " "))
        );
    }

    @Test
    void shouldRejectMissingPathArgument() throws IOException {
        // Arrange
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));

        ListDirectoryTool tool = createTool(workspace);

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of())
        );
    }

    private ListDirectoryTool createTool(Path workspace) {
        WorkspacePathResolver resolver = new WorkspacePathResolver(workspace);
        return new ListDirectoryTool(resolver);
    }
}
