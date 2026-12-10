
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
import java.util.List;
import java.util.Map;

public class ApplyPatchTool implements AgentTool {

    private static final int MAX_FILE_SIZE_BYTES = 1024 * 1024;

    private static final ToolDefinition DEFINITION =
            new ToolDefinition(
                    "function",
                    new FunctionDefinition(
                            "apply_patch",
                            "Replace one unique literal text block in an existing UTF-8 file. " +
                            "The old_text must occur exactly once. " +
                            "An empty new_text deletes the matched text. " +
                            "Maximum file size: 1 MB.",
                            Map.of(
                                    "type", "object",
                                    "properties", Map.of(
                                            "path", Map.of(
                                                    "type", "string",
                                                    "description", "Path of the existing file"
                                            ),
                                            "old_text", Map.of(
                                                    "type", "string",
                                                    "description", "Exact text block to find; must be unique"
                                            ),
                                            "new_text", Map.of(
                                                    "type", "string",
                                                    "description", "Replacement text; empty string deletes the matched block"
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

        // Ищем первое вхождение старого текста.
        int firstIndex = originalContent.indexOf(oldText);

        if (firstIndex < 0) {
            throw new IllegalArgumentException("Patch target was not found in file: " + requestedPath);
        }

        // Проверяем, что совпадение ровно одно.
        // Шаг в один символ позволяет обнаруживать и пересекающиеся совпадения.
        int secondIndex = originalContent.indexOf(oldText, firstIndex + 1);

        if (secondIndex >= 0) {
            throw new IllegalArgumentException("Patch target is ambiguous: found multiple occurrences in file: " + requestedPath);
        }

        String updatedContent =
                originalContent.substring(0, firstIndex)
                + newText
                + originalContent.substring(firstIndex + oldText.length());

        // Если фактически содержимое не меняется, не записываем файл.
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

    private String readFile(Path file, String requestedPath) {

        try (InputStream input = Files.newInputStream(
                file,
                StandardOpenOption.READ,
                LinkOption.NOFOLLOW_LINKS
        )) {
            // Читаем не более лимита + 1 байта.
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
     * Записывает результат во временный файл в той же директории,
     * а затем заменяет исходный файл.
     * По возможности используется атомарное перемещение.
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
                // Некоторые файловые системы не поддерживают атомарное перемещение.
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
                    // Временный файл уже не влияет на результат операции.
                    // В дальнейшем можно вынести такие ошибки в отдельный логгер.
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
}
