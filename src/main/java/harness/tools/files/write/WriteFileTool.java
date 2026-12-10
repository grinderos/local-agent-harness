
package harness.tools.files.write;

import harness.model.FunctionDefinition;
import harness.model.ToolDefinition;
import harness.tools.AgentTool;
import harness.workspace.WorkspacePathResolver;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;

public class WriteFileTool implements AgentTool {

    private static final int MAX_CONTENT_SIZE_BYTES = 1024 * 1024;

    private static final ToolDefinition DEFINITION =
            new ToolDefinition(
                    "function",
                    new FunctionDefinition(
                            "write_file",
                            "Replace the entire content of an existing UTF-8 text file " +
                            "inside the workspace. Does not create new files. " +
                            "Maximum content size: 1 MB.",
                            Map.of(
                                    "type", "object",
                                    "properties", Map.of(
                                            "path", Map.of(
                                                    "type", "string",
                                                    "description", "Path of the existing file"
                                            ),
                                            "content", Map.of(
                                                    "type", "string",
                                                    "description", "New complete file content"
                                            )
                                    ),
                                    "required", List.of("path", "content")
                            )
                    )
            );

    private final WorkspacePathResolver pathResolver;

    public WriteFileTool(WorkspacePathResolver pathResolver) {
        this.pathResolver = pathResolver;
    }

    @Override
    public ToolDefinition definition() {
        return DEFINITION;
    }

    @Override
    public String execute(Map<String, Object> arguments) {

        String requestedPath = getRequiredString(arguments, "path");
        String content = getContent(arguments);

        byte[] contentBytes = validateAndEncodeContent(content);

        // Для перезаписи файл уже должен существовать.
        Path file = pathResolver.resolveExisting(requestedPath);

        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("Path is not a regular file: " + requestedPath);
        }

        try {
            // WRITE + TRUNCATE_EXISTING полностью заменяют содержимое файла.
            // CREATE не указываем, поэтому отсутствующий файл не будет создан.
            Files.write(
                    file,
                    contentBytes,
                    StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    LinkOption.NOFOLLOW_LINKS
            );

            return "File overwritten successfully: " + getRelativePath(file);

        } catch (IOException e) {
            throw new UncheckedIOException("Failed to write file: " + requestedPath, e);
        }
    }

    private String getRequiredString(Map<String, Object> arguments, String name) {
        Object value = arguments == null ? null : arguments.get(name);

        if (!(value instanceof String stringValue) || stringValue.isBlank()) {
            throw new IllegalArgumentException("Tool argument '" + name + "' must be a non-empty string");
        }
        return stringValue;
    }

    private String getContent(Map<String, Object> arguments) {
        Object value = arguments == null ? null : arguments.get("content");

        if (!(value instanceof String content)) {
            throw new IllegalArgumentException("Tool argument 'content' must be a string");
        }

        return content;
    }

    private byte[] validateAndEncodeContent(String content) {
        if (content.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Binary content is not supported");
        }

        byte[] contentBytes = content.getBytes(StandardCharsets.UTF_8);

        if (contentBytes.length > MAX_CONTENT_SIZE_BYTES) {
            throw new IllegalArgumentException("Content is too large. Maximum allowed size: 1 MB");
        }

        return contentBytes;
    }

    private String getRelativePath(Path file) {
        return pathResolver.getWorkspaceRoot()
                .relativize(file)
                .toString()
                .replace('\\', '/');
    }
}
