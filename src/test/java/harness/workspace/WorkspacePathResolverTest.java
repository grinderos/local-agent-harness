package harness.workspace;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WorkspacePathResolverTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldResolveRelativePathInsideWorkspace() throws IOException {
        // Arrange
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));
        Path src = Files.createDirectory(workspace.resolve("src"));

        WorkspacePathResolver resolver = new WorkspacePathResolver(workspace);

        // Act
        Path result = resolver.resolveExisting("src");

        // Assert
        assertEquals(src.toRealPath(), result);
    }

    @Test
    void shouldResolveAbsolutePathInsideWorkspace() throws IOException {
        // Arrange
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));
        Path src = Files.createDirectory(workspace.resolve("src"));

        WorkspacePathResolver resolver = new WorkspacePathResolver(workspace);

        // Act
        Path result = resolver.resolveExisting(src.toString());

        // Assert
        assertEquals(src.toRealPath(), result);
    }

    @Test
    void shouldRejectPathOutsideWorkspace() throws IOException {
        // Arrange
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));
        Path outsideFile = Files.createFile(tempDir.resolve("outside.txt"));

        WorkspacePathResolver resolver = new WorkspacePathResolver(workspace);

        // Act & Assert
        assertThrows(
                SecurityException.class,
                () -> resolver.resolveExisting(outsideFile.toString())
        );
    }

    @Test
    void shouldRejectNonExistingPath() throws IOException {
        // Arrange
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));

        WorkspacePathResolver resolver = new WorkspacePathResolver(workspace);

        // Act & Assert
        assertThrows(
                UncheckedIOException.class,
                () -> resolver.resolveExisting("missing.txt")
        );
    }

    @Test
    void shouldRejectNullOrBlankPath() throws IOException {
        // Arrange
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));

        WorkspacePathResolver resolver = new WorkspacePathResolver(workspace);

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> resolver.resolveExisting(null)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> resolver.resolveExisting(" ")
        );
    }

    @Test
    void shouldReturnWorkspaceRoot() throws IOException {
        // Arrange
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));

        WorkspacePathResolver resolver = new WorkspacePathResolver(workspace);

        // Act
        Path result = resolver.getWorkspaceRoot();

        // Assert
        assertEquals(workspace.toRealPath(), result);
    }

    @Test
    void shouldResolveNewRelativeFilePathInsideWorkspace() throws IOException {
        // Arrange
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));
        Files.createDirectory(workspace.resolve("src"));

        WorkspacePathResolver resolver = new WorkspacePathResolver(workspace);

        // Act
        Path result = resolver.resolveForCreation("src/NewClass.java");

        // Assert
        assertEquals(workspace.resolve("src/NewClass.java"), result);
    }

    @Test
    void shouldResolveNewAbsoluteFilePathInsideWorkspace() throws IOException {
        // Arrange
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));
        WorkspacePathResolver resolver = new WorkspacePathResolver(workspace);

        Path expected = workspace.resolve("NewClass.java");

        // Act
        Path result = resolver.resolveForCreation(expected.toString());

        // Assert
        assertEquals(expected, result);
    }

    @Test
    void shouldRejectNewFilePathOutsideWorkspace() throws IOException {
        // Arrange
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));
        Path outside = tempDir.resolve("outside/NewClass.java");

        WorkspacePathResolver resolver = new WorkspacePathResolver(workspace);

        // Act & Assert
        assertThrows(
                SecurityException.class,
                () -> resolver.resolveForCreation(outside.toString())
        );
    }

    @Test
    void shouldRejectNewFileWhenParentDirectoryDoesNotExist() throws IOException {
        // Arrange
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));

        WorkspacePathResolver resolver = new WorkspacePathResolver(workspace);

        // Act & Assert
        assertThrows(
                UncheckedIOException.class,
                () -> resolver.resolveForCreation("missing/NewClass.java")
        );
    }

    @Test
    void shouldRejectNullOrBlankPathForCreation() throws IOException {
        // Arrange
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));

        WorkspacePathResolver resolver = new WorkspacePathResolver(workspace);

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> resolver.resolveForCreation(null)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> resolver.resolveForCreation(" ")
        );
    }
}
