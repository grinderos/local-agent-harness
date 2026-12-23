package harness.tools.files.read;

import harness.model.FunctionDefinition;
import harness.model.ToolDefinition;
import harness.tools.AgentTool;
import harness.workspace.WorkspacePathResolver;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.FileVisitor;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class SearchInFilesTool implements AgentTool {

    private static final int DEFAULT_MAX_RESULTS = 50;
    private static final int MAX_RESULTS = 100;
    private static final int MAX_DEPTH = 20;
    private static final long MAX_FILE_SIZE_BYTES = 1024 * 1024;

    private static final int CONTEXT_CHARS = 80;

    private static final Set<String> IGNORED_DIRECTORIES = Set.of(
            ".git",
            ".idea",
            ".gradle",
            "target",
            "build",
            "out",
            "node_modules"
    );

    private static final Set<String> TEXT_EXTENSIONS = Set.of(
            ".java", ".kt", ".kts", ".scala", ".groovy", ".xml", ".properties", ".yml", ".yaml", ".json", ".md", ".txt",
            ".sql", ".gradle", ".html", ".css", ".js", ".ts", ".tsx", ".jsx", ".py", ".cs", ".go", ".rs", ".c", ".h",
            ".cpp", ".hpp", ".sh", ".bat", ".ps1", ".toml", ".ini", ".conf", ".csv"
    );

    private static final Set<String> TEXT_FILE_NAMES = Set.of(
            ".gitignore",
            ".gitattributes",
            ".editorconfig",
            "dockerfile",
            "makefile",
            "jenkinsfile",
            "license",
            "notice"
    );

    private static final ToolDefinition DEFINITION =
            new ToolDefinition(
                    "function",
                    new FunctionDefinition(
                            "search_in_files",
                            "Search for a literal text fragment inside supported text files. " +
                            "The path can point to one supported text file (searches only that file) " +
                            "or to a directory (searches recursively). " +
                            "Matching is case-insensitive by default. " +
                            "Returns workspace-relative file paths, line numbers and snippets. " +
                            "This is substring search, not regular expression search. " +
                            "Skips common build and IDE directories when searching a directory. " +
                            "Maximum file size: 1 MB. " +
                            "Maximum traversal depth: 20.",
                            Map.of(
                                    "type", "object",
                                    "properties", Map.of(
                                            "path", Map.of(
                                                    "type", "string",
                                                    "description",
                                                    "Existing path inside the workspace: either one supported text file " +
                                                    "to search only that file, or a directory to search recursively."
                                            ),
                                            "query", Map.of(
                                                    "type", "string",
                                                    "description",
                                                    "Text fragment to find"
                                            ),
                                            "max_results", Map.of(
                                                    "type", "integer",
                                                    "description",
                                                    "Maximum number of matching lines",
                                                    "minimum", 1,
                                                    "maximum", MAX_RESULTS,
                                                    "default", DEFAULT_MAX_RESULTS
                                            ),
                                            "case_sensitive", Map.of(
                                                    "type", "boolean",
                                                    "description",
                                                    "Whether search should be case-sensitive",
                                                    "default", false
                                            )
                                    ),
                                    "required", List.of("path", "query")
                            )
                    )
            );

    private final WorkspacePathResolver pathResolver;

    public SearchInFilesTool(WorkspacePathResolver pathResolver) {
        this.pathResolver = pathResolver;
    }

    @Override
    public ToolDefinition definition() {
        return DEFINITION;
    }

    @Override
    public String execute(Map<String, Object> arguments) {

        String requestedPath = getRequiredString(arguments, "path");
        String query = getRequiredString(arguments, "query");

        int maxResults = getMaxResults(arguments);
        boolean caseSensitive = getCaseSensitive(arguments);

        Path searchPath = pathResolver.resolveExisting(requestedPath);

        if (Files.isDirectory(searchPath, LinkOption.NOFOLLOW_LINKS)) {
            return searchDirectory(searchPath, query, maxResults, caseSensitive);
        }

        if (Files.isRegularFile(searchPath, LinkOption.NOFOLLOW_LINKS)) {
            if (!isSupportedTextFile(searchPath)) {
                throw new IllegalArgumentException(
                        "Unsupported text file type for search_in_files: " + requestedPath);
            }
            return searchSingleFile(searchPath, query, maxResults, caseSensitive);
        }

        throw new IllegalArgumentException(
                "Search path is neither a supported text file nor a directory: " + requestedPath);
    }

    private String searchDirectory(Path searchRoot, String query, int maxResults, boolean caseSensitive) {
        String normalizedQuery = caseSensitive ? query : query.toLowerCase(Locale.ROOT);

        SearchStats stats = new SearchStats();

        try {
            Files.walkFileTree(
                    searchRoot,
                    Set.of(),
                    MAX_DEPTH,
                    buildFileVisitor(searchRoot, normalizedQuery, caseSensitive, maxResults, stats)
            );

        } catch (IOException e) {
            throw new IllegalStateException("Error searching files in directory: " + searchRoot, e);
        }

        return formatResults(stats, maxResults);
    }

    private String searchSingleFile(Path file, String query, int maxResults, boolean caseSensitive) {
        String normalizedQuery = caseSensitive ? query : query.toLowerCase(Locale.ROOT);
        SearchStats stats = new SearchStats();

        try {
            searchFile(file, normalizedQuery, caseSensitive, maxResults, stats);
        } catch (IOException e) {
            // A file that cannot be read is reported in the statistics, just as during directory traversal.
            stats.skippedUnreadableFiles++;
        }

        return formatResults(stats, maxResults);
    }

    private void searchFile(Path file, String normalizedQuery, boolean caseSensitive, int maxResults, SearchStats stats) throws IOException {

        // Do not read files that exceed the configured size limit.
        if (Files.size(file) > MAX_FILE_SIZE_BYTES) {
            stats.skippedLargeFiles++;
            return;
        }

        stats.scannedFiles++;

        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            int lineNumber = 0;

            while ((line = reader.readLine()) != null) {
                lineNumber++;

                String comparableLine = caseSensitive ? line : line.toLowerCase(Locale.ROOT);

                int matchIndex = comparableLine.indexOf(normalizedQuery);

                if (matchIndex < 0) {
                    continue;
                }

                // Once the limit is reached, look for one additional match to detect truncation.
                if (stats.matches.size() >= maxResults) {
                    stats.truncated = true;
                    return;
                }

                String snippet = createSnippet(line, matchIndex, normalizedQuery.length());
                SearchMatch searchMatch = new SearchMatch(file, lineNumber, snippet);
                stats.matches.add(searchMatch);
            }
        }
    }

    private boolean isSupportedTextFile(Path file) {

        String fileName = file.getFileName()
                .toString()
                .toLowerCase(Locale.ROOT);

        if (TEXT_FILE_NAMES.contains(fileName)) {
            return true;
        }

        int extensionIndex = fileName.lastIndexOf('.');

        if (extensionIndex <= 0) {
            return false;
        }
        String extension = fileName.substring(extensionIndex);

        return TEXT_EXTENSIONS.contains(extension);
    }

    private String createSnippet(String line, int matchIndex, int queryLength) {
        int start = Math.max(0, matchIndex - CONTEXT_CHARS);
        int end = Math.min(line.length(), matchIndex + queryLength + CONTEXT_CHARS);

        String snippet = line.substring(start, end).stripTrailing();

        if (start > 0) {
            snippet = "..." + snippet;
        }

        if (end < line.length()) {
            snippet += "...";
        }
        return snippet;
    }

    private String formatResults(SearchStats stats, int maxResults) {

        if (stats.matches.isEmpty()) {
            return "No matches found.\n" + formatStatistics(stats);
        }

        Set<Path> matchedFiles = new LinkedHashSet<>();

        for (SearchMatch match : stats.matches) {
            matchedFiles.add(match.file());
        }

        StringBuilder result = new StringBuilder();

        result.append("Found ")
                .append(stats.matches.size())
                .append(" matching line(s) in ")
                .append(matchedFiles.size())
                .append(" file(s):");

        for (SearchMatch match : stats.matches) {

            Path relativePath = pathResolver.workspaceRoot()
                    .relativize(match.file());

            String formattedPath = relativePath
                    .toString()
                    .replace('\\', '/');

            result.append(System.lineSeparator())
                    .append(formattedPath)
                    .append(":")
                    .append(match.lineNumber())
                    .append(": ")
                    .append(match.snippet());
        }

        if (stats.truncated) {
            result.append(System.lineSeparator())
                    .append(System.lineSeparator())
                    .append("Search truncated: more than ")
                    .append(maxResults)
                    .append(" matching lines found.");
        } else {
            result.append(System.lineSeparator())
                    .append(System.lineSeparator())
                    .append("Search completed.");
        }

        result.append(System.lineSeparator())
                .append(formatStatistics(stats));

        return result.toString();
    }

    private String formatStatistics(SearchStats stats) {

        return "Files scanned: " + stats.scannedFiles
               + "; skipped large files: " + stats.skippedLargeFiles
               + "; skipped unreadable files: " + stats.skippedUnreadableFiles;
    }

    private String getRequiredString(Map<String, Object> arguments, String name) {
        Object value = arguments == null
                ? null
                : arguments.get(name);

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

        if (!Double.isFinite(numericValue)
            || numericValue != Math.floor(numericValue)
            || numericValue < 1
            || numericValue > MAX_RESULTS) {

            throw new IllegalArgumentException("Argument 'max_results' must be between 1 and " + MAX_RESULTS);
        }
        return number.intValue();
    }

    private boolean getCaseSensitive(Map<String, Object> arguments) {
        Object value = arguments == null ? null : arguments.get("case_sensitive");

        if (value == null) {
            return false;
        }

        if (!(value instanceof Boolean caseSensitive)) {
            throw new IllegalArgumentException("Argument 'case_sensitive' must be boolean");
        }
        return caseSensitive;
    }

    private FileVisitor<Path> buildFileVisitor(Path searchRoot,
                                               String normalizedQuery,
                                               boolean caseSensitive,
                                               int maxResults,
                                               SearchStats stats) {
        return new SimpleFileVisitor<>() {

            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {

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

                if (!attributes.isRegularFile() || !isSupportedTextFile(file)) {
                    return FileVisitResult.CONTINUE;
                }

                try {
                    searchFile(file, normalizedQuery, caseSensitive, maxResults, stats);
                } catch (IOException e) {
                    // An unreadable file must not abort the search in the remaining workspace.
                    stats.skippedUnreadableFiles++;
                }
                return stats.truncated ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exception) {
                stats.skippedUnreadableFiles++;
                return FileVisitResult.CONTINUE;
            }
        };
    }

    private record SearchMatch(Path file,
                               int lineNumber,
                               String snippet) {
    }

    private static class SearchStats {

        private final List<SearchMatch> matches = new ArrayList<>();

        private int scannedFiles;
        private int skippedLargeFiles;
        private int skippedUnreadableFiles;

        private boolean truncated;
    }
}
