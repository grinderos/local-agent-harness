package harness.tools.files.write;

import harness.model.FunctionDefinition;
import harness.model.ToolDefinition;
import harness.tools.AgentTool;
import harness.workspace.WorkspacePathResolver;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public class ApplyPatchTool implements AgentTool {

    private static final int MAX_FILE_SIZE_BYTES = 1024 * 1024;

    private static final ToolDefinition DEFINITION =
            new ToolDefinition(
                    "function",
                    new FunctionDefinition(
                            "apply_patch",
                            "Replace one unique text block in an existing UTF-8 file. " +
                            "LF, CRLF and CR line endings are treated as equivalent when matching. " +
                            "The old_text must occur exactly once after line-ending normalization. " +
                            "Replacement line endings are adapted to the file's first detected line ending. " +
                            "An empty new_text deletes the matched text. Maximum file size: 1 MB.",
                            Map.of(
                                    "type", "object",
                                    "properties", Map.of(
                                            "path", Map.of(
                                                    "type", "string",
                                                    "description", "Path of the existing file"
                                            ),
                                            "old_text", Map.of(
                                                    "type", "string",
                                                    "description", "Text block to find; LF/CRLF/CR differences are ignored; the normalized block must be unique"
                                            ),
                                            "new_text", Map.of(
                                                    "type", "string",
                                                    "description", "Replacement text; line endings are adapted to the file's existing style; empty string deletes the matched block"
                                            )
                                    ),
                                    "required", List.of("path", "old_text", "new_text")
                            )
                    )
            );

    private final WorkspacePathResolver pathResolver;

    public ApplyPatchTool(WorkspacePathResolver pathResolver) {
        this.pathResolver = pathResolver;
    }

    @Override
    public ToolDefinition definition() {
        return DEFINITION;
    }

    @Override
    public String execute(Map<String, Object> arguments) {

        String requestedPath = getRequiredString(arguments, "path");
        String oldText = getRequiredText(arguments, "old_text");
        String newText = getRequiredText(arguments, "new_text");

        validateText(oldText, "old_text");
        validateText(newText, "new_text");

        Path file = pathResolver.resolveExisting(requestedPath);

        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("Path is not a regular file: " + requestedPath);
        }

        String originalContent = readFile(file, requestedPath);

        // Normalize line endings only for matching. Offsets map every normalized
        // character back to the original string so untouched file content stays byte-for-byte identical.
        NormalizedText normalizedOriginal = normalizeLineEndings(originalContent);
        String normalizedOldText = normalizeLineEndings(oldText).content();

        int firstIndex = normalizedOriginal.content().indexOf(normalizedOldText);
        if (firstIndex < 0) {
            throw new IllegalArgumentException(
                    "Patch target was not found in file (even after normalizing line endings): " + requestedPath
            );
        }

        // Enforce uniqueness after normalization, including occurrences that use different newline styles.
        // Starting at firstIndex + 1 also detects overlapping matches.
        int secondIndex = normalizedOriginal.content().indexOf(normalizedOldText, firstIndex + 1);
        if (secondIndex >= 0) {
            throw new IllegalArgumentException(
                    "Patch target is ambiguous after line-ending normalization: " + requestedPath
            );
        }

        int originalStart = normalizedOriginal.originalOffsets()[firstIndex];
        int originalEnd = normalizedOriginal.originalOffsets()[firstIndex + normalizedOldText.length()];

        String lineEnding = detectLineEnding(originalContent);
        String replacement = restoreLineEndings(normalizeLineEndings(newText).content(), lineEnding);
        String updatedContent = originalContent.substring(0, originalStart)
                + replacement
                + originalContent.substring(originalEnd);

        // If the actual file content does not change, avoid an unnecessary write.
        if (updatedContent.equals(originalContent)) {
            return "No changes applied: replacement content is identical.";
        }

        byte[] updatedBytes = updatedContent.getBytes(StandardCharsets.UTF_8);
        if (updatedBytes.length > MAX_FILE_SIZE_BYTES) {
            throw new IllegalArgumentException("Resulting file is too large. Maximum allowed size: 1 MB");
        }

        writeAtomically(file, updatedBytes, requestedPath);

        return "Patch applied successfully: " + getRelativePath(file) + " (1 replacement).";
    }

    private String getRequiredString(Map<String, Object> arguments, String name) {
        Object value = arguments == null ? null : arguments.get(name);

        if (!(value instanceof String stringValue) || stringValue.isBlank()) {
            throw new IllegalArgumentException("Tool argument '" + name + "' must be a non-empty string");
        }
        return stringValue;
    }

    private String getRequiredText(Map<String, Object> arguments, String name) {
        Object value = arguments == null ? null : arguments.get(name);

        if (!(value instanceof String text)) {
            throw new IllegalArgumentException("Tool argument '" + name + "' must be a string");
        }

        if (name.equals("old_text") && text.isEmpty()) {
            throw new IllegalArgumentException("Tool argument 'old_text' must not be empty");
        }

        return text;
    }

    private void validateText(String text, String argumentName) {
        if (text.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Binary content is not supported in argument: " + argumentName);
        }
    }

    private NormalizedText normalizeLineEndings(String source) {
        StringBuilder normalized = new StringBuilder(source.length());
        int[] offsets = new int[source.length() + 1];
        int sourceIndex = 0;
        int normalizedIndex = 0;

        while (sourceIndex < source.length()) {
            offsets[normalizedIndex] = sourceIndex;
            char current = source.charAt(sourceIndex);

            if (current == '\r') {
                normalized.append('\n');
                sourceIndex++;
                if (sourceIndex < source.length() && source.charAt(sourceIndex) == '\n') {
                    sourceIndex++;
                }
            } else {
                normalized.append(current);
                sourceIndex++;
            }
            normalizedIndex++;
        }

        offsets[normalizedIndex] = source.length();
        return new NormalizedText(
                normalized.toString(),
                Arrays.copyOf(offsets, normalizedIndex + 1)
        );
    }

    /** Uses the first line-ending sequence as the file's preferred convention. */
    private String detectLineEnding(String content) {
        for (int index = 0; index < content.length(); index++) {
            char current = content.charAt(index);
            if (current == '\r') {
                return index + 1 < content.length() && content.charAt(index + 1) == '\n'
                        ? "\r\n"
                        : "\r";
            }
            if (current == '\n') {
                return "\n";
            }
        }
        return System.lineSeparator();
    }

    private String restoreLineEndings(String normalizedText, String lineEnding) {
        return "\n".equals(lineEnding)
                ? normalizedText
                : normalizedText.replace("\n", lineEnding);
    }

    private String readFile(Path file, String requestedPath) {

        try (InputStream input = Files.newInputStream(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            // Read no more than the limit + 1 byte to guard against a file changing after size checks.
            byte[] content = input.readNBytes(MAX_FILE_SIZE_BYTES + 1);

            if (content.length > MAX_FILE_SIZE_BYTES) {
                throw new IllegalArgumentException("File is too large. Maximum allowed size: 1 MB");
            }

            return decodeUtf8(content, requestedPath);

        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read file: " + requestedPath, e);
        }
    }

    private String decodeUtf8(byte[] content, String requestedPath) {
        try {
            String text = StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content))
                    .toString();

            if (text.indexOf('\0') >= 0) {
                throw new IllegalArgumentException("Binary files are not supported: " + requestedPath);
            }

            return text;

        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("File is not valid UTF-8 text: " + requestedPath, e);
        }
    }

    /**
     * Writes to a temporary file in the same directory and then replaces the source file.
     * An atomic move is used when the filesystem supports it.
     */
    private void writeAtomically(Path file, byte[] content, String requestedPath) {

        Path tempFile = null;

        try {
            tempFile = Files.createTempFile(
                    file.getParent(),
                    ".harness-",
                    ".tmp"
            );

            Files.write(
                    tempFile,
                    content,
                    StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING
            );

            try {
                Files.move(
                        tempFile,
                        file,
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE
                );

            } catch (AtomicMoveNotSupportedException e) {
                Files.move(
                        tempFile,
                        file,
                        StandardCopyOption.REPLACE_EXISTING
                );
            }

        } catch (IOException e) {
            throw new UncheckedIOException("Failed to apply patch to file: " + requestedPath, e);

        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException e) {
                    // The temporary file no longer affects the operation result.
                }
            }
        }
    }

    private String getRelativePath(Path file) {
        return pathResolver.getWorkspaceRoot()
                .relativize(file)
                .toString()
                .replace('\\', '/');
    }

    private record NormalizedText(String content, int[] originalOffsets) {
    }
}
