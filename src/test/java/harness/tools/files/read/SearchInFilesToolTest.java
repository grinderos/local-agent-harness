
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

class SearchInFilesToolTest {

    private static final int MAX_FILE_SIZE_BYTES = 1024 * 1024;

    @TempDir
    Path tempDir;

    private Path workspace;
    private SearchInFilesTool tool;

    @BeforeEach
    void setUp() throws IOException {
        workspace = Files.createDirectory(tempDir.resolve("workspace"));

        WorkspacePathResolver pathResolver = new WorkspacePathResolver(workspace);

        tool = new SearchInFilesTool(pathResolver);
    }

    @Test
    void shouldFindTextCaseInsensitivelyByDefault() throws IOException {
        // Arrange
        Files.writeString(
                workspace.resolve("Main.java"),
                "public class Main {\n" +
                "    // Hello Agent\n" +
                "}"
        );

        // Act
        String result = search(".", "hello agent");

        // Assert
        assertTrue(result.contains("Found 1 matching line(s) in 1 file(s):"));
        assertTrue(result.contains("Main.java:2:"));
        assertTrue(result.contains("Hello Agent"));
    }

    @Test
    void shouldRespectCaseSensitiveOption() throws IOException {
        // Arrange
        Files.writeString(
                workspace.resolve("Main.java"),
                "agent\n" +
                "Agent\n"
        );

        // Act
        String result = tool.execute(Map.of(
                "path", ".",
                "query", "Agent",
                "case_sensitive", true
        ));

        // Assert
        assertTrue(result.contains("Found 1 matching line(s) in 1 file(s):"));
        assertTrue(result.contains("Main.java:2:"));
        assertFalse(result.contains("Main.java:1:"));
    }

    @Test
    void shouldSearchLiteralSubstringInsteadOfRegularExpression() throws IOException {
        // Arrange
        Files.writeString(
                workspace.resolve("Example.java"),
                "value=a.b\n" +
                "value=axb\n"
        );

        // Act
        String result = search(".", "a.b");

        // Assert
        assertTrue(result.contains("Example.java:1:"));
        assertFalse(result.contains("Example.java:2:"));
    }

    @Test
    void shouldReturnOneMatchPerLineEvenWhenQueryOccursSeveralTimes() throws IOException {
        // Arrange
        Files.writeString(
                workspace.resolve("Example.java"),
                "needle needle needle\n" +
                "nothing here\n" +
                "needle again\n"
        );

        // Act
        String result = search(".", "needle");

        // Assert
        assertTrue(result.contains("Found 2 matching line(s) in 1 file(s):"));
        assertTrue(result.contains("Example.java:1:"));
        assertTrue(result.contains("Example.java:3:"));
        assertFalse(result.contains("Example.java:2:"));
    }

    @Test
    void shouldFindMatchesInMultipleFilesAndReturnWorkspaceRelativePaths() throws IOException {
        // Arrange
        Path sourceDirectory = Files.createDirectories(workspace.resolve("src/main/java"));

        Path testDirectory = Files.createDirectories(workspace.resolve("src/test/java"));

        Files.writeString(sourceDirectory.resolve("Agent.java"), "class Agent { /* special-marker */ }");

        Files.writeString(testDirectory.resolve("AgentTest.java"), "// special-marker");

        // Act
        String result = search(".", "special-marker");

        // Assert
        assertTrue(result.contains("Found 2 matching line(s) in 2 file(s):"));
        assertTrue(result.contains("src/main/java/Agent.java:1:"));
        assertTrue(result.contains("src/test/java/AgentTest.java:1:"));
    }

    @Test
    void shouldLimitLengthOfContextSnippet() throws IOException {
        // Arrange
        String line = "x".repeat(100) + "needle" + "y".repeat(100);

        Files.writeString(
                workspace.resolve("Example.java"),
                line
        );

        // Act
        String result = search(".", "needle");

        // Assert
        assertTrue(result.contains("..."));
        assertTrue(result.contains("needle"));
        assertTrue(result.contains("Example.java:1:"));
    }

    @Test
    void shouldSkipIgnoredDirectories() throws IOException {
        // Arrange
        Path targetDirectory = Files.createDirectories(workspace.resolve("target"));

        Path gitDirectory = Files.createDirectories(workspace.resolve(".git"));

        Path sourceDirectory = Files.createDirectories(workspace.resolve("src"));

        Files.writeString(targetDirectory.resolve("Generated.java"), "search-marker");

        Files.writeString(gitDirectory.resolve("History.java"), "search-marker");

        Files.writeString(sourceDirectory.resolve("Source.java"), "search-marker");

        // Act
        String result = search(".", "search-marker");

        // Assert
        assertTrue(result.contains("Found 1 matching line(s) in 1 file(s):"));
        assertTrue(result.contains("src/Source.java:1:"));
        assertFalse(result.contains("target/Generated.java"));
        assertFalse(result.contains(".git/History.java"));
    }

    @Test
    void shouldSkipFilesWithUnsupportedExtensions() throws IOException {
        // Arrange
        Files.writeString(workspace.resolve("payload.bin"), "search-marker");

        // Act
        String result = search(".", "search-marker");

        // Assert
        assertTrue(result.contains("No matches found."));
        assertTrue(result.contains("Files scanned: 0"));
    }

    @Test
    void shouldSkipFilesLargerThanOneMegabyte() throws IOException {
        // Arrange
        Path largeFile = workspace.resolve("large.txt");

        Files.write(
                largeFile,
                new byte[MAX_FILE_SIZE_BYTES + 1]
        );

        Files.writeString(workspace.resolve("small.txt"), "search-marker");

        // Act
        String result = search(".", "search-marker");

        // Assert
        assertTrue(result.contains("small.txt:1:"));
        assertTrue(result.contains("skipped large files: 1"));
    }

    @Test
    void shouldTruncateResultsWhenMoreMatchingLinesExist()
            throws IOException {
        // Arrange
        Files.writeString(
                workspace.resolve("Example.java"),
                "needle one\n" +
                "needle two\n" +
                "needle three\n"
        );

        // Act
        String result = tool.execute(Map.of(
                "path", ".",
                "query", "needle",
                "max_results", 2
        ));

        // Assert
        assertTrue(result.contains("Found 2 matching line(s) in 1 file(s):"));
        assertTrue(result.contains("Example.java:1:"));
        assertTrue(result.contains("Example.java:2:"));
        assertFalse(result.contains("Example.java:3:"));
        assertTrue(result.contains("Search truncated: more than 2 matching lines found."));
    }

    @Test
    void shouldNotTruncateWhenTotalMatchesEqualLimit() throws IOException {
        // Arrange
        Files.writeString(
                workspace.resolve("Example.java"),
                "needle one\n" +
                "needle two\n" +
                "nothing here\n"
        );

        // Act
        String result = tool.execute(Map.of(
                "path", ".",
                "query", "needle",
                "max_results", 2
        ));

        // Assert
        assertTrue(result.contains("Found 2 matching line(s) in 1 file(s):"));
        assertTrue(result.contains("Search completed."));
        assertFalse(result.contains("Search truncated"));
    }

    @Test
    void shouldReturnStatisticsWhenNoMatchesFound() throws IOException {
        // Arrange
        Files.writeString(workspace.resolve("Main.java"), "public class Main {}");

        // Act
        String result = search(".", "missing-marker");

        // Assert
        assertTrue(result.contains("No matches found."));
        assertTrue(result.contains("Files scanned: 1"));
        assertTrue(result.contains("skipped large files: 0"));
        assertTrue(result.contains("skipped unreadable files: 0"));
    }

    @Test
    void shouldContinueSearchWhenFileContainsInvalidUtf8()
            throws IOException {
        // Arrange
        Files.write(
                workspace.resolve("broken.txt"),
                new byte[]{(byte) 0xC3, (byte) 0x28}
        );

        Files.writeString(workspace.resolve("valid.txt"), "search-marker");

        // Act
        String result = search(".", "search-marker");

        // Assert
        assertTrue(result.contains("valid.txt:1:"));
        assertTrue(result.contains("skipped unreadable files: 1"));
    }

    @Test
    void shouldRejectFileInsteadOfDirectory() throws IOException {
        // Arrange
        Files.writeString(workspace.resolve("file.txt"), "search-marker");

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> search("file.txt", "search-marker")
        );
    }

    @Test
    void shouldRejectDirectoryOutsideWorkspace() throws IOException {
        // Arrange
        Path outsideDirectory = Files.createDirectory(tempDir.resolve("outside"));

        // Act & Assert
        assertThrows(
                SecurityException.class,
                () -> search(outsideDirectory.toString(), "needle")
        );
    }

    @Test
    void shouldRejectNonExistingDirectory() {
        // Act & Assert
        assertThrows(
                UncheckedIOException.class,
                () -> search("missing", "needle")
        );
    }

    @Test
    void shouldRejectMissingOrBlankRequiredArguments() {
        // Missing path
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("query", "needle"))
        );

        // Missing query
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("path", "."))
        );

        // Blank path
        assertThrows(
                IllegalArgumentException.class,
                () -> search(" ", "needle")
        );

        // Blank query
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
        // Arrange
        List<Object> invalidValues = List.of(0, 101, 1.5, "2");

        // Act & Assert
        for (Object value : invalidValues) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> tool.execute(Map.of(
                            "path", ".",
                            "query", "needle",
                            "max_results", value
                    )),
                    "Expected rejection for max_results = " + value
            );
        }
    }

    @Test
    void shouldRejectNonBooleanCaseSensitiveArgument() {
        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of(
                        "path", ".",
                        "query", "needle",
                        "case_sensitive", "true"
                ))
        );
    }

    private String search(String path, String query) {
        return tool.execute(Map.of(
                "path", path,
                "query", query
        ));
    }
}
