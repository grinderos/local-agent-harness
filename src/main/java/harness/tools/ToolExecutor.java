package harness.tools;

import harness.model.FunctionCall;
import harness.model.ToolCall;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class ToolExecutor {

    private final Path allowedRoot;

    public ToolExecutor(Path allowedRoot) {
        this.allowedRoot = Objects.requireNonNull(allowedRoot).toAbsolutePath().normalize();
    }

    public String execute(ToolCall toolCall) {
        if (toolCall == null || toolCall.function() == null) {
            throw new IllegalArgumentException("Invalid tool call");
        }

        FunctionCall function = toolCall.function();

        return switch (function.name()) {
            case "list_directory" -> listDirectory(function.arguments());
            default -> throw new IllegalArgumentException("Unknown tool: " + function.name());
        };
    }

    private String listDirectory(Map<String, Object> arguments) {
        System.out.println("Called list_directory.");
        Object pathArgument = arguments == null ? null : arguments.get("path");

        if (!(pathArgument instanceof String pathValue) || pathValue.isBlank()) {
            throw new IllegalArgumentException("Tool argument 'path' must be a non-empty string");
        }

        try {
            // Получаем реальные пути с учётом символических ссылок.
            Path root = allowedRoot.toRealPath();
            Path directory = Path.of(pathValue).toRealPath();

            // Не разрешаем выходить за пределы рабочей директории.
            if (!directory.startsWith(root)) {
                throw new SecurityException("Access outside workspace is not allowed");
            }

            if (!Files.isDirectory(directory)) {
                throw new IllegalArgumentException("Path is not a directory: " + pathValue);
            }

            try (Stream<Path> entries = Files.list(directory)) {
                String result = entries
                        .sorted(Comparator.comparing(path -> path.getFileName().toString(), String.CASE_INSENSITIVE_ORDER))
                        .map(path -> {
                            String type = Files.isDirectory(path) ? "[DIR] " : "[FILE] ";
                            return type + path.getFileName();
                        })
                        .collect(Collectors.joining(System.lineSeparator()));

                return result.isEmpty() ? "(Directory is empty)" : result;
            }

        } catch (IOException e) {
            throw new UncheckedIOException(
                    "Failed to list directory: " + pathValue,
                    e
            );
        } catch (InvalidPathException e) {
            throw new IllegalArgumentException(
                    "Invalid directory path: " + pathValue,
                    e
            );
        }
    }
}