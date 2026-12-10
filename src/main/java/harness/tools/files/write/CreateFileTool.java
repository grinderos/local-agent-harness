
package harness.tools.files.write;

import harness.model.FunctionDefinition;
import harness.model.ToolDefinition;
import harness.tools.AgentTool;
import harness.workspace.WorkspacePathResolver;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;

public class CreateFileTool implements AgentTool {

    private static final int MAX_CONTENT_SIZE_BYTES = 1024 * 1024;

    private static final ToolDefinition DEFINITION =
            new ToolDefinition(
                    "function",
                    new FunctionDefinition(
                            "create_file",
                            "Create a new UTF-8 text file inside the workspace. " +
                            "Does not overwrite existing files. " +
                            "Parent directory must already exist. " +
                            "Maximum content size: 1 MB.",
                            Map.of(
                                    "type", "object",
                                    "properties", Map.of(
                                            "path", Map.of(
                                                    "type", "string",
                                                    "description", "Path of the new file"
                                            ),
                                            "content", Map.of(
                                                    "type", "string",
                                                    "description", "Content of the new file"
                                            )
                                    ),
                                    "required", List.of("path", "content")
                            )
                    )
            );

    private final WorkspacePathResolver pathResolver;

    public CreateFileTool(WorkspacePathResolver pathResolver) {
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

        Path file = pathResolver.resolveForCreation(requestedPath);

        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("File already exists: " + requestedPath);
        }

        try {
            // CREATE_NEW гарантирует, что существующий файл не будет перезаписан.
            Files.write(
                    file,
                    contentBytes,
                    StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE
            );

            return "File created successfully: " + getRelativePath(file);

        } catch (FileAlreadyExistsException e) {
            // Защита от ситуации, когда файл появился между проверкой и записью.
            throw new IllegalArgumentException("File already exists: " + requestedPath, e);

        } catch (IOException e) {
            throw new UncheckedIOException("Failed to create file: " + requestedPath, e
            );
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

        // Пустое содержимое разрешено: можно создать пустой файл.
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
