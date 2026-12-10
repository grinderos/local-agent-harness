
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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class DeleteFileToolTest {

    @TempDir
    Path tempDir;

    private Path workspace;
    private WorkspacePathResolver pathResolver;
    private DeleteFileTool tool;

    @BeforeEach
    void setUp() throws IOException {
        workspace = Files.createDirectory(tempDir.resolve("workspace"));

        pathResolver = new WorkspacePathResolver(workspace);

        // В обычном сценарии тестов подтверждаем удаление.
        tool = new DeleteFileTool(pathResolver, path -> true);
    }

    @Test
    void shouldDeleteFileWhenApproved() throws IOException {
        // Arrange
        Path file = Files.writeString(
                workspace.resolve("Example.java"),
                "class Example {}"
        );

        AtomicReference<String> approvedPath = new AtomicReference<>();
        AtomicInteger confirmationCalls = new AtomicInteger();

        DeleteFileTool approvingTool = new DeleteFileTool(
                pathResolver,
                relativePath -> {
                    approvedPath.set(relativePath);
                    confirmationCalls.incrementAndGet();
                    return true;
                }
        );

        // Act
        String result = delete(approvingTool, "Example.java");

        // Assert
        assertFalse(Files.exists(file));
        assertEquals("Example.java", approvedPath.get());
        assertEquals(1, confirmationCalls.get());
        assertTrue(result.contains("File deleted successfully"));
    }

    @Test
    void shouldDeleteFileInsideNestedDirectory() throws IOException {
        // Arrange
        Path directory = Files.createDirectories(
                workspace.resolve("src/main/java")
        );

        Path file = Files.writeString(
                directory.resolve("Example.java"),
                "class Example {}"
        );

        // Act
        String result = delete(tool, "src/main/java/Example.java");

        // Assert
        assertFalse(Files.exists(file));
        assertTrue(result.contains("src/main/java/Example.java"));
    }

    @Test
    void shouldNotDeleteFileWhenApprovalIsRejected() throws IOException {
        // Arrange
        Path file = Files.writeString(
                workspace.resolve("Example.java"),
                "class Example {}"
        );

        AtomicInteger confirmationCalls = new AtomicInteger();

        DeleteFileTool rejectingTool = new DeleteFileTool(
                pathResolver,
                relativePath -> {
                    confirmationCalls.incrementAndGet();
                    return false;
                }
        );

        // Act
        String result = delete(rejectingTool, "Example.java");

        // Assert
        assertTrue(Files.exists(file));
        assertEquals("class Example {}", Files.readString(file));
        assertEquals(1, confirmationCalls.get());
        assertTrue(result.contains("Deletion cancelled by user"));
    }

    @Test
    void shouldNotAskForApprovalForPathOutsideWorkspace()
            throws IOException {
        // Arrange
        Path outsideFile = Files.writeString(
                tempDir.resolve("outside.txt"),
                "Original content"
        );

        AtomicBoolean confirmationCalled = new AtomicBoolean(false);

        DeleteFileTool approvingTool = new DeleteFileTool(
                pathResolver,
                relativePath -> {
                    confirmationCalled.set(true);
                    return true;
                }
        );

        // Act & Assert
        assertThrows(
                SecurityException.class,
                () -> delete(approvingTool, outsideFile.toString())
        );

        assertFalse(confirmationCalled.get());
        assertTrue(Files.exists(outsideFile));
        assertEquals("Original content", Files.readString(outsideFile));
    }

    @Test
    void shouldRejectDirectoryInsteadOfFile() throws IOException {
        // Arrange
        Path directory = Files.createDirectory(
                workspace.resolve("directory")
        );

        AtomicBoolean confirmationCalled = new AtomicBoolean(false);

        DeleteFileTool approvingTool = new DeleteFileTool(
                pathResolver,
                relativePath -> {
                    confirmationCalled.set(true);
                    return true;
                }
        );

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> delete(approvingTool, "directory")
        );

        assertFalse(confirmationCalled.get());
        assertTrue(Files.exists(directory));
    }

    @Test
    void shouldNotDeleteWorkspaceRoot() {
        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> delete(tool, ".")
        );
    }

    @Test
    void shouldRejectNonExistingFileWithoutAskingForApproval() {
        // Arrange
        AtomicBoolean confirmationCalled = new AtomicBoolean(false);

        DeleteFileTool approvingTool = new DeleteFileTool(
                pathResolver,
                relativePath -> {
                    confirmationCalled.set(true);
                    return true;
                }
        );

        // Act & Assert
        assertThrows(
                UncheckedIOException.class,
                () -> delete(approvingTool, "missing.txt")
        );

        assertFalse(confirmationCalled.get());
    }

    @Test
    void shouldRejectSymbolicLink() throws IOException {
        // Arrange
        Path target = Files.writeString(
                workspace.resolve("target.txt"),
                "Important content"
        );

        Path link = workspace.resolve("link.txt");

        try {
            Files.createSymbolicLink(link, target);
        } catch (UnsupportedOperationException | IOException e) {
            // На некоторых Windows-конфигурациях создание ссылок запрещено.
            org.junit.jupiter.api.Assumptions.assumeTrue(
                    false,
                    "Symbolic links are not supported in this environment: " + e
            );
        }

        AtomicBoolean confirmationCalled = new AtomicBoolean(false);

        DeleteFileTool approvingTool = new DeleteFileTool(
                pathResolver,
                relativePath -> {
                    confirmationCalled.set(true);
                    return true;
                }
        );

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> delete(approvingTool, "link.txt")
        );

        assertFalse(confirmationCalled.get());
        assertTrue(Files.exists(target));
        assertTrue(Files.isSymbolicLink(link));
    }

    @Test
    void shouldRejectMissingOrBlankPathArgument() {
        // Missing path
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of())
        );

        // Blank path
        assertThrows(
                IllegalArgumentException.class,
                () -> delete(tool, " ")
        );

        // Null arguments
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(null)
        );

        // Invalid argument type
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("path", 123))
        );
    }

    @Test
    void shouldRejectNullApprovalProvider() {
        // Act & Assert
        assertThrows(
                NullPointerException.class,
                () -> new DeleteFileTool(pathResolver, null)
        );
    }

    private String delete(DeleteFileTool deleteTool, String path) {
        return deleteTool.execute(Map.of("path", path));
    }
}
