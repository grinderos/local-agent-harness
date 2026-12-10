package harness.tools.files.read;

import harness.model.FunctionDefinition;
import harness.model.ToolDefinition;
import harness.tools.AgentTool;
import harness.workspace.WorkspacePathResolver;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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
                                                    "description", "Directory path"
                                            )
                                    ),
                                    "required", List.of("path")
                            )
                    )
            );

    private final WorkspacePathResolver pathResolver;

    public ListDirectoryTool(WorkspacePathResolver pathResolver) {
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

        if (!(pathArgument instanceof String pathValue)
            || pathValue.isBlank()) {
            throw new IllegalArgumentException("Tool argument 'path' must be a non-empty string");
        }

        Path directory = pathResolver.resolveExisting(pathValue);

        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("Path is not a directory: " + pathValue);
        }

        try (Stream<Path> entries = Files.list(directory)) {

            String result = entries
                    .sorted(Comparator.comparing(
                            path -> path.getFileName().toString(),
                            String.CASE_INSENSITIVE_ORDER
                    ))
                    .map(this::formatEntry)
                    .collect(Collectors.joining(System.lineSeparator()));

            return result.isEmpty()
                    ? "(Directory is empty)"
                    : result;

        } catch (IOException e) {
            throw new UncheckedIOException("Failed to list directory: " + pathValue, e);
        }
    }

    private String formatEntry(Path path) {

        if (Files.isSymbolicLink(path)) {
            return "[LINK] " + path.getFileName();
        }

        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            return "[DIR] " + path.getFileName();
        }

        return "[FILE] " + path.getFileName();
    }
}