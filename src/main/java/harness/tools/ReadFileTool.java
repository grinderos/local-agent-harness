package harness.tools;

import harness.model.FunctionDefinition;
import harness.model.ToolDefinition;
import harness.workspace.WorkspacePathResolver;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public class ReadFileTool implements AgentTool {

    private static final int MAX_FILE_SIZE_BYTES = 128 * 1024;

    private static final ToolDefinition DEFINITION =
            new ToolDefinition(
                    "function",
                    new FunctionDefinition(
                            "read_file",
                            """
                            Read the UTF-8 text content of a file inside the workspace.
                            Maximum file size: 128 KB.
                            Do not use for binary files.
                            """,
                            Map.of(
                                    "type", "object",
                                    "properties", Map.of(
                                            "path", Map.of(
                                                    "type", "string",
                                                    "description", "File path"
                                            )
                                    ),
                                    "required", List.of("path")
                            )
                    )
            );

    private final WorkspacePathResolver pathResolver;

    public ReadFileTool(WorkspacePathResolver pathResolver) {
        this.pathResolver = pathResolver;
    }

    @Override
    public ToolDefinition definition() {
        return DEFINITION;
    }

    @Override
    public String execute(Map<String, Object> arguments) {

        Object pathArgument = arguments == null
                ? null
                : arguments.get("path");

        if (!(pathArgument instanceof String pathValue) || pathValue.isBlank()) {
            throw new IllegalArgumentException("Tool argument 'path' must be a non-empty string");
        }

        Path file = pathResolver.resolveExisting(pathValue);

        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("Path is not a regular file: " + pathValue);
        }

        try (InputStream input = Files.newInputStream(file)) {

            // Читаем не более MAX_FILE_SIZE_BYTES + 1 байта. Это защищает от ситуации, когда файл изменился после проверки его размера.
            byte[] content = input.readNBytes(MAX_FILE_SIZE_BYTES + 1);

            if (content.length > MAX_FILE_SIZE_BYTES) {
                throw new IllegalArgumentException("File is too large. Maximum allowed size: 128 KB");
            }

            String text = decodeUtf8(content);

            // NUL-символ характерен для многих бинарных файлов.
            if (text.indexOf('\0') >= 0) {
                throw new IllegalArgumentException("Binary files are not supported");
            }

            return text.isEmpty()
                    ? "(File is empty)"
                    : text;

        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read file: " + pathValue, e);
        }
    }

    private String decodeUtf8(byte[] content) {
        try {
            return StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content))
                    .toString();

        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("File is not valid UTF-8 text", e
            );
        }
    }
}