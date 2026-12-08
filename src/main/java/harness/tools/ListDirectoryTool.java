package harness.tools;

import harness.model.FunctionDefinition;
import harness.model.ToolDefinition;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Инструмент чтения директории
 */
public class ListDirectoryTool implements AgentTool {

    private static final ToolDefinition DEFINITION =
            new ToolDefinition(
                    "function",
                    new FunctionDefinition(
                            "list_directory",
                            "List files and directories at the specified path. "
                            + "Do not read file contents.",
                            Map.of(
                                    "type", "object",
                                    "properties", Map.of(
                                            "path", Map.of(
                                                    "type", "string",
                                                    "description",
                                                    "Absolute directory path"
                                            )
                                    ),
                                    "required", List.of("path")
                            )
                    )
            );

    private final Path allowedRoot;

    public ListDirectoryTool(Path allowedRoot) {
        this.allowedRoot = allowedRoot
                .toAbsolutePath()
                .normalize();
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

        try {
            Path root = allowedRoot.toRealPath();
            Path directory = Path.of(pathValue).toRealPath();

            // Проверяем, что запрошенный путь находится
            // внутри разрешённой рабочей директории.
            if (!directory.startsWith(root)) {
                throw new SecurityException("Access outside workspace is not allowed");
            }

            if (!Files.isDirectory(directory)) {
                throw new IllegalArgumentException("Path is not a directory: " + pathValue);
            }

            try (Stream<Path> entries = Files.list(directory)) {
                String result = entries
                        .sorted(Comparator.comparing(
                                path -> path.getFileName().toString(),
                                String.CASE_INSENSITIVE_ORDER
                        ))
                        .map(path -> {
                            String type = Files.isDirectory(path) ? "[DIR] " : "[FILE] ";
                            return type + path.getFileName();
                        })
                        .collect(Collectors.joining(System.lineSeparator()));

                return result.isEmpty() ? "(Directory is empty)" : result;
            }

        } catch (IOException e) {
            throw new UncheckedIOException("Failed to list directory: " + pathValue, e);
        } catch (InvalidPathException e) {
            throw new IllegalArgumentException("Invalid directory path: " + pathValue, e);
        }
    }
}