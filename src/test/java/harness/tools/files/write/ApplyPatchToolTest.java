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

class ApplyPatchToolTest {

    private static final int MAX_FILE_SIZE_BYTES = 1024 * 1024;

    @TempDir
    Path tempDir;

    private Path workspace;
    private ApplyPatchTool tool;

    @BeforeEach
    void setUp() throws IOException {
        workspace = Files.createDirectory(tempDir.resolve("workspace"));

        WorkspacePathResolver pathResolver =
                new WorkspacePathResolver(workspace);

        tool = new ApplyPatchTool(pathResolver);
    }

    @Test
    void shouldReplaceUniqueText() throws IOException {
        Path file = workspace.resolve("Example.java");

        Files.writeString(
                file,
                "public class Example {\n" +
                "    private String name = \"Old\";\n" +
                "}\n"
        );

        String oldText = "private String name = \"Old\";";
        String newText = "private String name = \"New\";";

        String result = patch("Example.java", oldText, newText);
        String updatedContent = Files.readString(file);

        assertTrue(updatedContent.contains(newText));
        assertFalse(updatedContent.contains(oldText));
        assertTrue(result.contains("Patch applied successfully"));
        assertTrue(result.contains("Example.java"));
    }

    @Test
    void shouldReplaceMultilineBlock() throws IOException {
        Path file = workspace.resolve("Example.java");

        Files.writeString(
                file,
                "class Example {\n" +
                "    void oldMethod() {\n" +
                "        System.out.println(\"old\");\n" +
                "    }\n" +
                "}\n"
        );

        String oldText =
                "    void oldMethod() {\n" +
                "        System.out.println(\"old\");\n" +
                "    }";

        String newText =
                "    void newMethod() {\n" +
                "        System.out.println(\"new\");\n" +
                "    }";

        patch("Example.java", oldText, newText);
        String updatedContent = Files.readString(file);

        assertTrue(updatedContent.contains(newText));
        assertFalse(updatedContent.contains("oldMethod"));
        assertFalse(updatedContent.contains("old"));
    }

    @Test
    void shouldDeleteMatchedTextWhenReplacementIsEmpty() throws IOException {
        Path file = workspace.resolve("Example.java");

        Files.writeString(
                file,
                "class Example {\n" +
                "    // obsolete comment\n" +
                "    void run() {}\n" +
                "}\n"
        );

        patch("Example.java", "    // obsolete comment\n", "");
        String updatedContent = Files.readString(file);

        assertFalse(updatedContent.contains("obsolete comment"));
        assertTrue(updatedContent.contains("void run()"));
    }

    @Test
    void shouldReplaceLfPatchInCrLfFileAndPreserveCrLf() throws IOException {
        Path file = workspace.resolve("CrLfExample.java");
        String originalContent = "class Example {\r\n"
                + "    void oldMethod() {\r\n"
                + "        run();\r\n"
                + "    }\r\n"
                + "}\r\n";
        Files.writeString(file, originalContent);

        String oldText = "    void oldMethod() {\n"
                + "        run();\n"
                + "    }";
        String newText = "    void newMethod() {\n"
                + "        execute();\n"
                + "    }";

        patch("CrLfExample.java", oldText, newText);

        assertEquals("class Example {\r\n"
                + "    void newMethod() {\r\n"
                + "        execute();\r\n"
                + "    }\r\n"
                + "}\r\n", Files.readString(file));
    }

    @Test
    void shouldReplaceCrLfPatchInLfFileAndPreserveLf() throws IOException {
        Path file = workspace.resolve("LfExample.java");
        String originalContent = "class Example {\n"
                + "    void oldMethod() {\n"
                + "        run();\n"
                + "    }\n"
                + "}\n";
        Files.writeString(file, originalContent);

        String oldText = "    void oldMethod() {\r\n"
                + "        run();\r\n"
                + "    }";
        String newText = "    void newMethod() {\r\n"
                + "        execute();\r\n"
                + "    }";

        patch("LfExample.java", oldText, newText);

        assertEquals("class Example {\n"
                + "    void newMethod() {\n"
                + "        execute();\n"
                + "    }\n"
                + "}\n", Files.readString(file));
    }

    @Test
    void shouldRejectNormalizedAmbiguousMatchesAcrossDifferentLineEndings() throws IOException {
        Path file = workspace.resolve("MixedLineEndings.txt");
        String originalContent = "first\r\nneedle\r\nmiddle\nneedle\nlast";
        Files.writeString(file, originalContent);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> patch("MixedLineEndings.txt", "needle\n", "replacement\n")
        );

        assertTrue(exception.getMessage().contains("ambiguous"));
        assertEquals(originalContent, Files.readString(file));
    }

    @Test
    void shouldRejectWhenOldTextIsNotFoundWithoutChangingFile() throws IOException {
        Path file = workspace.resolve("Example.java");
        String originalContent = "class Example {}";

        Files.writeString(file, originalContent);

        assertThrows(
                IllegalArgumentException.class,
                () -> patch("Example.java", "MissingClass", "NewClass")
        );

        assertEquals(originalContent, Files.readString(file));
    }

    @Test
    void shouldRejectAmbiguousMatchWithoutChangingFile() throws IOException {
        Path file = workspace.resolve("Example.java");

        String originalContent =
                "class Example {\n" +
                "    int value = 1;\n" +
                "    int value = 1;\n" +
                "}\n";

        Files.writeString(file, originalContent);

        assertThrows(
                IllegalArgumentException.class,
                () -> patch(
                        "Example.java",
                        "int value = 1;",
                        "int value = 2;"
                )
        );

        assertEquals(originalContent, Files.readString(file));
    }

    @Test
    void shouldDetectOverlappingMatches() throws IOException {
        Path file = workspace.resolve("example.txt");
        String originalContent = "aaa";

        Files.writeString(file, originalContent);

        assertThrows(
                IllegalArgumentException.class,
                () -> patch("example.txt", "aa", "b")
        );

        assertEquals(originalContent, Files.readString(file));
    }

    @Test
    void shouldAllowWhitespaceOnlyOldText() throws IOException {
        Path file = workspace.resolve("Example.java");

        Files.writeString(
                file,
                "class Example {\n" +
                "    \n" +
                "}\n"
        );

        patch("Example.java", "    ", "        ");

        assertTrue(Files.readString(file).contains("        "));
    }

    @Test
    void shouldReturnWithoutWritingWhenReplacementIsIdentical() throws IOException {
        Path file = workspace.resolve("Example.java");
        String originalContent = "class Example {}";

        Files.writeString(file, originalContent);

        String result = patch(
                "Example.java",
                "class Example",
                "class Example"
        );

        assertTrue(result.contains("No changes applied"));
        assertEquals(originalContent, Files.readString(file));
    }

    @Test
    void shouldRejectDirectoryInsteadOfFile() throws IOException {
        Files.createDirectory(workspace.resolve("directory"));

        assertThrows(
                IllegalArgumentException.class,
                () -> patch("directory", "old", "new")
        );
    }

    @Test
    void shouldRejectPathOutsideWorkspace() throws IOException {
        Path outsideFile = tempDir.resolve("outside.txt");
        Files.writeString(outsideFile, "Original content");

        assertThrows(
                SecurityException.class,
                () -> patch(outsideFile.toString(), "Original", "New")
        );

        assertEquals("Original content", Files.readString(outsideFile));
    }

    @Test
    void shouldRejectNonExistingFile() {
        assertThrows(
                UncheckedIOException.class,
                () -> patch("missing.txt", "old", "new")
        );
    }

    @Test
    void shouldRejectInvalidArguments() throws IOException {
        Files.writeString(
                workspace.resolve("Example.java"),
                "class Example {}"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of(
                        "old_text", "Example",
                        "new_text", "NewExample"
                ))
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of(
                        "path", "Example.java",
                        "new_text", "NewExample"
                ))
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of(
                        "path", "Example.java",
                        "old_text", "Example"
                ))
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of(
                        "path", " ",
                        "old_text", "Example",
                        "new_text", "NewExample"
                ))
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> patch("Example.java", "", "NewExample")
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(Map.of(
                        "path", "Example.java",
                        "old_text", "Example",
                        "new_text", 123
                ))
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> tool.execute(null)
        );
    }

    @Test
    void shouldRejectBinaryReplacementWithoutChangingFile() throws IOException {
        Path file = workspace.resolve("Example.java");
        String originalContent = "class Example {}";

        Files.writeString(file, originalContent);

        assertThrows(
                IllegalArgumentException.class,
                () -> patch("Example.java", "Example", "New\u0000Example")
        );

        assertEquals(originalContent, Files.readString(file));
    }

    @Test
    void shouldRejectBinarySourceFile() throws IOException {
        Path file = workspace.resolve("invalid.txt");

        Files.write(file, new byte[]{
                (byte) 0xC3,
                (byte) 0x28
        });

        assertThrows(
                IllegalArgumentException.class,
                () -> patch("invalid.txt", "old", "new")
        );
    }

    @Test
    void shouldRejectFileLargerThanLimit() throws IOException {
        Path file = workspace.resolve("large.txt");

        Files.write(file, new byte[MAX_FILE_SIZE_BYTES + 1]);

        assertThrows(
                IllegalArgumentException.class,
                () -> patch("large.txt", "old", "new")
        );
    }

    @Test
    void shouldRejectResultLargerThanLimitWithoutChangingFile() throws IOException {
        Path file = workspace.resolve("Example.java");
        String originalContent = "x";

        Files.writeString(file, originalContent);

        String largeReplacement = "a".repeat(MAX_FILE_SIZE_BYTES + 1);

        assertThrows(
                IllegalArgumentException.class,
                () -> patch("Example.java", "x", largeReplacement)
        );

        assertEquals(originalContent, Files.readString(file));
    }

    private String patch(String path, String oldText, String newText) {
        return tool.execute(Map.of(
                "path", path,
                "old_text", oldText,
                "new_text", newText
        ));
    }
}
