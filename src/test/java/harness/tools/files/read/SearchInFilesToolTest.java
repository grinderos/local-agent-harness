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
    void shouldDescribeSingleFileAndDirectoryPathModesForModel() {
        String description = tool.definition().function().description();
        Map<?, ?> properties = (Map<?, ?>) tool.definition().function().parameters().get("properties");
        Map<?, ?> pathProperty = (Map<?, ?>) properties.get("path");

        assertTrue(description.contains("one supported text file"));
        assertTrue(description.contains("directory"));
        assertTrue(((String) pathProperty.get("description")).contains("search only that file"));
    }

    @Test
    void shouldFindTextCaseInsensitivelyByDefault() throws IOException {
        Files.writeString(
                workspace.resolve("Main.java"),
                "public class Main {\n" +
                "    // Hello Agent\n" +
                "}"
        );

        String result = search(".", "hello agent");

        assertTrue(result.contains("Found 1 matching line(s) in 1 file(s):"));
        assertTrue(result.contains("Main.java:2:"));
        assertTrue(result.contains("Hello Agent"));
    }

    @Test
    void shouldRespectCaseSensitiveOption() throws IOException {
        Files.writeString(
                workspace.resolve("Main.java"),
                "agent\n" +
                "Agent\n"
        );

        String result = tool.execute(Map.of(
                "path", ".",
                "query", "Agent",
                "case_sensitive", true
        ));

        assertTrue(result.contains("Found 1 matching line(s) in 1 file(s):"));
        assertTrue(result.contains("Main.java:2:"));
        assertFalse(result.contains("Main.java:1:"));
    }

    @Test
    void shouldSearchLiteralSubstringInsteadOfRegularExpression() throws IOException {
        Files.writeString(
                workspace.resolve("Example.java"),
                "value=a.b\n" +
                "value=axb\n"
        );

        String result = search(".", "a.b");

        assertTrue(result.contains("Example.java:1:"));
        assertFalse(result.contains("Example.java:2:"));
    }

    @Test
    void shouldReturnOneMatchPerLineEvenWhenQueryOccursSeveralTimes() throws IOException {
        Files.writeString(
                workspace.resolve("Example.java"),
                "needle needle needle\n" +
                "nothing here\n" +
                "needle again\n"
        );

        String result = search(".", "needle");

        assertTrue(result.contains("Found 2 matching line(s) in 1 file(s):"));
        assertTrue(result.contains("Example.java:1:"));
        assertTrue(result.contains("Example.java:3:"));
        assertFalse(result.contains("Example.java:2:"));
    }

    @Test
    void shouldFindMatchesInMultipleFilesAndReturnWorkspaceRelativePaths() throws IOException {
        Path sourceDirectory = Files.createDirectories(workspace.resolve("src/main/java"));
        Path testDirectory = Files.createDirectories(workspace.resolve("src/test/java"));

        Files.writeString(sourceDirectory.resolve("Agent.java"), "class Agent { /* special-marker */ }");
        Files.writeString(testDirectory.resolve("AgentTest.java"), "// special-marker");

        String result = search(".", "special-marker");

        assertTrue(result.contains("Found 2 matching line(s) in 2 file(s):"));
        assertTrue(result.contains("src/main/java/Agent.java:1:"));
        assertTrue(result.contains("src/test/java/AgentTest.java:1:"));
    }

    @Test
    void shouldSearchOnlyTheSpecifiedFileWhenPathIsAFile() throws IOException {
        Path sourceDirectory = Files.createDirectories(workspace.resolve("src/main/java/demo"));
        Path targetFile = sourceDirectory.resolve("JsonTaskRepository.java");
        Path siblingFile = sourceDirectory.resolve("OtherRepository.java");

        Files.writeString(targetFile, "class JsonTaskRepository { void persist() {} }");
        Files.writeString(siblingFile, "class OtherRepository { void persist() {} }");

        String result = search("src/main/java/demo/JsonTaskRepository.java", "persist()");

        assertTrue(result.contains("Found 1 matching line(s) in 1 file(s):"));
        assertTrue(result.contains("src/main/java/demo/JsonTaskRepository.java:1:"));
        assertFalse(result.contains("OtherRepository.java"));
        assertTrue(result.contains("persist()"));
    }

    @Test
    void shouldLimitLengthOfContextSnippet() throws IOException {
        String line = "x".repeat(100) + "needle" + "y".repeat(100);
        Files.writeString(workspace.resolve("Example.java"), line);

        String result = search(".", "needle");

        assertTrue(result.contains("..."));
        assertTrue(result.contains("needle"));
        assertTrue(result.contains("Example.java:1:"));
    }

    @Test
    void shouldSkipIgnoredDirectories() throws IOException {
        Path targetDirectory = Files.createDirectories(workspace.resolve("target"));
        Path gitDirectory = Files.createDirectories(workspace.resolve(".git"));
        Path sourceDirectory = Files.createDirectories(workspace.resolve("src"));

        Files.writeString(targetDirectory.resolve("Generated.java"), "search-marker");
        Files.writeString(gitDirectory.resolve("History.java"), "search-marker");
        Files.writeString(sourceDirectory.resolve("Source.java"), "search-marker");

        String result = search(".", "search-marker");

        assertTrue(result.contains("Found 1 matching line(s) in 1 file(s):"));
        assertTrue(result.contains("src/Source.java:1:"));
        assertFalse(result.contains("target/Generated.java"));
        assertFalse(result.contains(".git/History.java"));
    }

    @Test
    void shouldSkipFilesWithUnsupportedExtensionsDuringDirectorySearch() throws IOException {
        Files.writeString(workspace.resolve("payload.bin"), "search-marker");

        String result = search(".", "search-marker");

        assertTrue(result.contains("No matches found."));
        assertTrue(result.contains("Files scanned: 0"));
    }

    @Test
    void shouldRejectUnsupportedFileWhenItIsPassedDirectly() throws IOException {
        Path binaryFile = workspace.resolve("payload.bin");
        Files.writeString(binaryFile, "search-marker");

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> search("payload.bin", "search-marker")
        );

        assertTrue(exception.getMessage().contains("Unsupported text file type"));
    }

    @Test
    void shouldSkipFilesLargerThanOneMegabyteDuringDirectorySearch() throws IOException {
        Path largeFile = workspace.resolve("large.txt");
        Files.write(largeFile, new byte[MAX_FILE_SIZE_BYTES + 1]);
        Files.writeString(workspace.resolve("small.txt"), "search-marker");

        String result = search(".", "search-marker");

        assertTrue(result.contains("small.txt:1:"));
        assertTrue(result.contains("skipped large files: 1"));
    }

    @Test
    void shouldSkipASingleFileLargerThanOneMegabyte() throws IOException {
        Path largeFile = workspace.resolve("large.txt");
        Files.write(largeFile, new byte[MAX_FILE_SIZE_BYTES + 1]);

        String result = search("large.txt", "search-marker");

        assertTrue(result.contains("No matches found."));
        assertTrue(result.contains("Files scanned: 0"));
        assertTrue(result.contains("skipped large files: 1"));
    }

    @Test
    void shouldTruncateResultsWhenMoreMatchingLinesExist() throws IOException {
        Files.writeString(
                workspace.resolve("Example.java"),
                "needle one\n" +
                "needle two\n" +
                "needle three\n"
        );

        String result = tool.execute(Map.of(
                "path", ".",
                "query", "needle",
                "max_results", 2
        ));

        assertTrue(result.contains("Found 2 matching line(s) in 1 file(s):"));
        assertTrue(result.contains("Example.java:1:"));
        assertTrue(result.contains("Example.java:2:"));
        assertFalse(result.contains("Example.java:3:"));
        assertTrue(result.contains("Search truncated: more than 2 matching lines found."));
    }

    @Test
    void shouldTruncateResultsWhenMoreMatchingLinesExistInSingleFileMode() throws IOException {
        Path targetFile = workspace.resolve("Example.java");
        Files.writeString(targetFile, "needle one\nneedle two\nneedle three\n");

        String result = tool.execute(Map.of(
                "path", "Example.java",
                "query", "needle",
                "max_results", 2
        ));

        assertTrue(result.contains("Found 2 matching line(s) in 1 file(s):"));
        assertTrue(result.contains("Example.java:1:"));
        assertTrue(result.contains("Example.java:2:"));
        assertFalse(result.contains("Example.java:3:"));
        assertTrue(result.contains("Search truncated: more than 2 matching lines found."));
    }

    @Test
    void shouldNotTruncateWhenTotalMatchesEqualLimit() throws IOException {
        Files.writeString(
                workspace.resolve("Example.java"),
                "needle one\n" +
                "needle two\n" +
                "nothing here\n"
        );

        String result = tool.execute(Map.of(
                "path", ".",
                "query", "needle",
                "max_results", 2
        ));

        assertTrue(result.contains("Found 2 matching line(s) in 1 file(s):"));
        assertTrue(result.contains("Search completed."));
        assertFalse(result.contains("Search truncated"));
    }

    @Test
    void shouldReturnStatisticsWhenNoMatchesFound() throws IOException {
        Files.writeString(workspace.resolve("Main.java"), "public class Main {}");

        String result = search(".", "missing-marker");

        assertTrue(result.contains("No matches found."));
        assertTrue(result.contains("Files scanned: 1"));
        assertTrue(result.contains("skipped large files: 0"));
        assertTrue(result.contains("skipped unreadable files: 0"));
    }

    @Test
    void shouldContinueDirectorySearchWhenFileContainsInvalidUtf8() throws IOException {
        Files.write(
                workspace.resolve("broken.txt"),
                new byte[]{(byte) 0xC3, (byte) 0x28}
        );
        Files.writeString(workspace.resolve("valid.txt"), "search-marker");

        String result = search(".", "search-marker");

        assertTrue(result.contains("valid.txt:1:"));
        assertTrue(result.contains("skipped unreadable files: 1"));
    }

    @Test
    void shouldReportSingleFileAsUnreadableWhenItContainsInvalidUtf8() throws IOException {
        Files.write(
                workspace.resolve("broken.txt"),
                new byte[]{(byte) 0xC3, (byte) 0x28}
        );

        String result = search("broken.txt", "search-marker");

        assertTrue(result.contains("No matches found."));
        assertTrue(result.contains("Files scanned: 1"));
        assertTrue(result.contains("skipped unreadable files: 1"));
    }

    @Test
    void shouldRejectDirectoryOutsideWorkspace() throws IOException {
        Path outsideDirectory = Files.createDirectory(tempDir.resolve("outside"));

        assertThrows(
                SecurityException.class,
                () -> search(outsideDirectory.toString(), "needle")
        );
    }

    @Test
    void shouldRejectFileOutsideWorkspace() throws IOException {
        Path outsideFile = tempDir.resolve("outside.txt");
        Files.writeString(outsideFile, "needle");

        assertThrows(
                SecurityException.class,
                () -> search(outsideFile.toString(), "needle")
        );
    }

    @Test
    void shouldRejectNonExistingPath() {
        assertThrows(
                UncheckedIOException.class,
                () -> search("missing", "needle")
        );
    }

    @Test
    void shouldRejectMissingOrBlankRequiredArguments() {
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("query", "needle"))
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of("path", "."))
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> search(" ", "needle")
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> search(".", " ")
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(null)
        );
    }

    @Test
    void shouldRejectInvalidMaxResults() {
        List<Object> invalidValues = List.of(0, 101, 1.5, "2");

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
