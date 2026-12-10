
package harness.tools.files.read;

import harness.workspace.WorkspacePathResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SearchFilesToolTest {

    @TempDir
    Path tempDir;

    private Path workspace;
    private SearchFilesTool tool;

    @BeforeEach
    void setUp() throws IOException {
        workspace = Files.createDirectory(tempDir.resolve("workspace"));

        WorkspacePathResolver pathResolver = new WorkspacePathResolver(workspace);

        tool = new SearchFilesTool(pathResolver);
    }

    @Test
    void shouldFindFileByExactNameIgnoringCase() throws IOException {
        // Arrange
        Path file = workspace.resolve("Agent.java");
        Files.createFile(file);

        // Act
        String result = search(".", "AGENT.JAVA");

        // Assert
        assertTrue(result.contains("Found 1 file(s):"));
        assertTrue(result.contains("Agent.java"));
        assertTrue(result.contains("Search completed."));
    }

    @Test
    void shouldFindFilesByPartialNameInNestedDirectories() throws IOException {
        // Arrange
        Path sourceDirectory = Files.createDirectories(workspace.resolve("src/main/java"));

        Path testDirectory = Files.createDirectories(workspace.resolve("src/test/java"));

        Files.createFile(sourceDirectory.resolve("AgentService.java"));
        Files.createFile(testDirectory.resolve("AgentTest.java"));

        // Act
        String result = search(".", "agent");

        // Assert
        assertTrue(result.contains("Found 2 file(s):"));
        assertTrue(result.contains("src/main/java/AgentService.java"));
        assertTrue(result.contains("src/test/java/AgentTest.java"));
    }

    @Test
    void shouldReturnWorkspaceRelativePathsWhenSearchingInsideSubdirectory()
            throws IOException {
        // Arrange
        Path sourceDirectory = Files.createDirectories(workspace.resolve("src/main/java"));

        Files.createFile(sourceDirectory.resolve("AppConfig.java"));

        // Act
        String result = search("src", "config");

        // Assert
        assertTrue(result.contains("src/main/java/AppConfig.java"));
    }

    @Test
    void shouldReturnMessageWhenNoFilesFound() throws IOException {
        // Arrange
        Files.createFile(workspace.resolve("Main.java"));

        // Act
        String result = search(".", "Controller");

        // Assert
        assertTrue(result.contains("No files found."));
    }

    @Test
    void shouldSkipIgnoredDirectories() throws IOException {
        // Arrange
        Path targetDirectory = Files.createDirectories(workspace.resolve("target"));

        Path gitDirectory = Files.createDirectories(workspace.resolve(".git"));

        Path sourceDirectory = Files.createDirectories(workspace.resolve("src"));

        Files.createFile(targetDirectory.resolve("Generated.java"));
        Files.createFile(gitDirectory.resolve("Generated.java"));
        Files.createFile(sourceDirectory.resolve("Generated.java"));

        // Act
        String result = search(".", "Generated");

        // Assert
        assertTrue(result.contains("Found 1 file(s):"));
        assertTrue(result.contains("src/Generated.java"));
        assertFalse(result.contains("target/Generated.java"));
        assertFalse(result.contains(".git/Generated.java"));
    }

    @Test
    void shouldLimitResultsWhenMoreMatchesExist() throws IOException {
        // Arrange
        Files.createFile(workspace.resolve("AgentOne.java"));
        Files.createFile(workspace.resolve("AgentTwo.java"));
        Files.createFile(workspace.resolve("AgentThree.java"));

        // Act
        String result = tool.execute(Map.of(
                "path", ".",
                "name", "Agent",
                "max_results", 2
        ));

        // Assert
        assertTrue(result.contains("Found 2 file(s):"));
        assertTrue(result.contains("Search stopped: more than 2 matches found."));
    }

    @Test
    void shouldNotTruncateResultsWhenTotalMatchesEqualLimit() throws IOException {
        // Arrange
        Files.createFile(workspace.resolve("AgentOne.java"));
        Files.createFile(workspace.resolve("AgentTwo.java"));

        // Act
        String result = tool.execute(Map.of(
                "path", ".",
                "name", "Agent",
                "max_results", 2
        ));

        // Assert
        assertTrue(result.contains("Found 2 file(s):"));
        assertTrue(result.contains("Search completed."));
        assertFalse(result.contains("Search stopped"));
    }

    @Test
    void shouldSearchWhenRootDirectoryHasIgnoredName() throws IOException {
        // Arrange
        Path targetDirectory = Files.createDirectory(workspace.resolve("target"));

        Files.createFile(targetDirectory.resolve("Generated.java"));

        // Act
        String result = search("target", "Generated");

        // Assert
        assertTrue(result.contains("Found 1 file(s):"));
        assertTrue(result.contains("target/Generated.java"));
    }

    @Test
    void shouldRejectFileInsteadOfDirectory() throws IOException {
        // Arrange
        Files.createFile(workspace.resolve("file.txt"));

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> search("file.txt", "file")
        );
    }

    @Test
    void shouldRejectDirectoryOutsideWorkspace() throws IOException {
        // Arrange
        Path outsideDirectory = Files.createDirectory(tempDir.resolve("outside"));

        // Act & Assert
        assertThrows(
                SecurityException.class,
                () -> search(outsideDirectory.toString(), "file")
        );
    }

    @Test
    void shouldRejectNonExistingDirectory() {
        // Act & Assert
        assertThrows(
                UncheckedIOException.class,
                () -> search("missing", "file")
        );
    }

    @Test
    void shouldRejectMissingOrBlankRequiredArguments() {
        // Missing path
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("name", "Agent"))
        );

        // Missing name
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("path", "."))
        );

        // Blank path
        assertThrows(
                IllegalArgumentException.class,
                () -> search(" ", "Agent")
        );

        // Blank name
        assertThrows(
                IllegalArgumentException.class,
                () -> search(".", " ")
        );

        // Null arguments
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(null)
        );
    }

    @Test
    void shouldRejectInvalidMaxResults() {
        // Act & Assert
        List<Object> invalidValues = List.of(0, 101, 1.5, "2");

        for (Object value : invalidValues) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> tool.execute(Map.of(
                            "path", ".",
                            "name", "Agent",
                            "max_results", value
                    )),
                    "Expected rejection for max_results = " + value
            );
        }
    }

    private String search(String path, String name) {
        return tool.execute(Map.of(
                "path", path,
                "name", name
        ));
    }
}
