package harness.tools.files.read;

import harness.model.FunctionDefinition;
import harness.model.ToolDefinition;
import harness.tools.AgentTool;
import harness.workspace.WorkspacePathResolver;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.FileVisitor;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class SearchFilesTool implements AgentTool {

    private static final int DEFAULT_MAX_RESULTS = 50;
    private static final int MAX_RESULTS = 100;
    private static final int MAX_DEPTH = 20;

    private static final Set<String> IGNORED_DIRECTORIES = Set.of(
            ".git",
            ".idea",
            ".gradle",
            "target",
            "build",
            "out",
            "node_modules"
    );

    private static final ToolDefinition DEFINITION =
            new ToolDefinition(
                    "function",
                    new FunctionDefinition(
                            "search_files",
                            "Search for files recursively by filename. " +
                            "Matching is case-insensitive and uses substring matching. " +
                                    "Returns paths relative to the workspace root. " +
                                    "Skips common build and IDE directories. " +
                                    "Maximum search depth: 20.",
                            Map.of(
                                    "type", "object",
                                    "properties", Map.of(
                                            "path", Map.of(
                                                    "type", "string",
                                                    "description",
                                                    "Directory to start searching from"
                                            ),
                                            "name", Map.of(
                                                    "type", "string",
                                                    "description",
                                                    "Filename or part of filename to search for"
                                            ),
                                            "max_results", Map.of(
                                                    "type", "integer",
                                                    "description",
                                                    "Maximum number of results",
                                                    "minimum", 1,
                                                    "maximum", MAX_RESULTS,
                                                    "default", DEFAULT_MAX_RESULTS
                                            )
                                    ),
                                    "required", List.of("path", "name")
                            )
                    )
            );

    private final WorkspacePathResolver pathResolver;

    public SearchFilesTool(WorkspacePathResolver pathResolver) {
        this.pathResolver = pathResolver;
    }

    @Override
    public ToolDefinition definition() {
        return DEFINITION;
    }

    @Override
    public String execute(Map<String, Object> arguments) {

        String requestedPath = getRequiredString(arguments, "path");
        String nameQuery = getRequiredString(arguments, "name");

        int maxResults = getMaxResults(arguments);

        Path searchRoot = pathResolver.resolveExisting(requestedPath);

        if (!Files.isDirectory(searchRoot, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("Search path is not a directory: " + requestedPath);
        }

        return search(searchRoot, nameQuery, maxResults);
    }

    private String search(Path searchRoot, String nameQuery, int maxResults) {

        String normalizedQuery = nameQuery.toLowerCase(Locale.ROOT);

        List<Path> matches = new ArrayList<>();

        // Используем массив, чтобы изменять значение внутри анонимного visitor.
        boolean[] truncated = {false};

        try {
            Files.walkFileTree(
                    searchRoot,
                    Set.of(),
                    MAX_DEPTH,
                    buildFileVisitor(searchRoot, normalizedQuery, matches, truncated, maxResults)
            );

        } catch (IOException e) {
            throw new IllegalStateException("Error searching files in directory: " + searchRoot, e);
        }

        return formatResults(matches, truncated[0], maxResults);
    }

    private String formatResults(List<Path> matches, boolean truncated, int maxResults) {

        if (matches.isEmpty()) {
            return "No files found.";
        }

        StringBuilder result = new StringBuilder();

        result.append("Found ")
                .append(matches.size())
                .append(" file(s):")
                .append(System.lineSeparator());

        Path workspaceRoot = pathResolver.getWorkspaceRoot();

        for (Path match : matches) {
            String relativePath = workspaceRoot
                    .relativize(match)
                    .toString()
                    .replace('\\', '/');

            result.append("- ")
                    .append(relativePath)
                    .append(System.lineSeparator());
        }

        if (truncated) {
            result.append(System.lineSeparator())
                    .append("Search stopped: more than ")
                    .append(maxResults)
                    .append(" matches found. Increase max_results to see more.");
        } else {
            result.append(System.lineSeparator())
                    .append("Search completed.");
        }

        result.append(System.lineSeparator())
                .append("Maximum traversal depth: ")
                .append(MAX_DEPTH);

        return result.toString();
    }

    private String getRequiredString(Map<String, Object> arguments, String name) {
        Object value = arguments == null ? null : arguments.get(name);

        if (!(value instanceof String stringValue) || stringValue.isBlank()) {
            throw new IllegalArgumentException("Tool argument '" + name + "' must be a non-empty string");
        }
        return stringValue;
    }

    private int getMaxResults(Map<String, Object> arguments) {
        Object value = arguments == null ? null : arguments.get("max_results");

        if (value == null) {
            return DEFAULT_MAX_RESULTS;
        }

        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException("Argument 'max_results' must be an integer");
        }

        double numericValue = number.doubleValue();

        if (!Double.isFinite(numericValue) || numericValue != Math.floor(numericValue)
            || numericValue < 1 || numericValue > MAX_RESULTS) {

            throw new IllegalArgumentException("Argument 'max_results' must be between 1 and " + MAX_RESULTS);
        }

        return number.intValue();
    }

    private FileVisitor<Path> buildFileVisitor(Path searchRoot,
                                               String normalizedQuery,
                                               List<Path> matches,
                                               boolean[] truncated,
                                               int maxResults) {
        return new SimpleFileVisitor<>() {

            @Override
            public FileVisitResult preVisitDirectory(
                    Path directory,
                    BasicFileAttributes attributes
            ) {

                // Не пропускаем саму корневую директорию поиска,
                // даже если она названа target или build.
                if (!directory.equals(searchRoot)) {
                    String directoryName = directory
                            .getFileName()
                            .toString()
                            .toLowerCase(Locale.ROOT);

                    if (IGNORED_DIRECTORIES.contains(directoryName)) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                }

                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {

                // Символические ссылки и другие типы объектов
                // не считаем обычными файлами.
                if (!attributes.isRegularFile()) {
                    return FileVisitResult.CONTINUE;
                }

                String fileName = file.getFileName()
                        .toString()
                        .toLowerCase(Locale.ROOT);

                if (fileName.contains(normalizedQuery)) {

                    // Ищем дополнительное совпадение,
                    // чтобы понять, действительно ли есть ещё результаты.
                    if (matches.size() == maxResults) {
                        truncated[0] = true;
                        return FileVisitResult.TERMINATE;
                    }

                    matches.add(file);
                }

                return FileVisitResult.CONTINUE;
            }

        };
    }
}
