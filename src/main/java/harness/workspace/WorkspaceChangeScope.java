package harness.workspace;

import java.nio.file.Path;
import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/** Enforces the exact file paths authorized by an approved Agent plan. */
public final class WorkspaceChangeScope {

    private final WorkspacePathResolver pathResolver;
    private final Set<Path> allowedFiles;
    private final Set<String> allowedFileLabels;

    public WorkspaceChangeScope(WorkspacePathResolver pathResolver, Collection<String> allowedFileChanges) {
        this.pathResolver = Objects.requireNonNull(pathResolver, "Path resolver must not be null");
        Objects.requireNonNull(allowedFileChanges, "Allowed file changes must not be null");

        Set<Path> paths = new HashSet<>();
        Set<String> labels = new HashSet<>();
        for (String value : allowedFileChanges) {
            Path relative = normalizeAllowedPath(value);
            if (!paths.add(relative)) {
                throw new IllegalArgumentException("Duplicate allowed file path: " + value);
            }
            labels.add(relative.toString().replace('\\', '/'));
        }
        this.allowedFiles = Set.copyOf(paths);
        this.allowedFileLabels = Set.copyOf(labels);
    }

    /** Resolves the requested path through the same real-path checks as the underlying file tool. */
    public void requireAllowed(String toolName, String requestedPath) {
        if (requestedPath == null || requestedPath.isBlank()) {
            throw new IllegalArgumentException("File path must not be empty");
        }

        Path resolved = switch (toolName) {
            case "create_file" -> pathResolver.resolveForCreation(requestedPath);
            case "write_file", "apply_patch", "delete_file" -> pathResolver.resolveExisting(requestedPath);
            default -> throw new IllegalArgumentException("Unsupported scoped file tool: " + toolName);
        };
        Path relative = pathResolver.getWorkspaceRoot().relativize(resolved).normalize();
        if (!allowedFiles.contains(relative)) {
            String path = relative.toString().replace('\\', '/');
            String allowed = allowedFileLabels.isEmpty()
                    ? "none"
                    : String.join(", ", allowedFileLabels.stream().sorted().toList());
            throw new SecurityException("File change is outside the approved plan scope: " + path
                    + ". Files authorized by the approved plan: " + allowed
                    + ". Request a revised plan before changing additional files.");
        }
    }

    private Path normalizeAllowedPath(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Allowed file path must not be empty");
        }
        String portable = value.trim().replace('\\', '/');
        if (portable.length() > 512) {
            throw new IllegalArgumentException("Allowed file path must not exceed 512 characters: " + value);
        }
        if (portable.startsWith("/") || portable.matches("^[A-Za-z]:.*") || portable.contains(":")) {
            throw new IllegalArgumentException("Allowed file path must be workspace-relative: " + value);
        }
        if (portable.contains("*") || portable.contains("?")) {
            throw new IllegalArgumentException("Wildcard paths are not allowed in the file-change scope: " + value);
        }
        String[] segments = portable.split("/", -1);
        for (String segment : segments) {
            if (segment.isBlank() || ".".equals(segment) || "..".equals(segment)) {
                throw new IllegalArgumentException("Allowed file path contains an invalid segment: " + value);
            }
            if (".git".equalsIgnoreCase(segment)) {
                throw new IllegalArgumentException("Git metadata cannot be included in the file-change scope: " + value);
            }
        }
        Path relative = Path.of(portable).normalize();
        if (relative.isAbsolute() || relative.getNameCount() == 0 || relative.startsWith("..")) {
            throw new IllegalArgumentException("Allowed file path must stay inside the workspace: " + value);
        }
        return relative;
    }
}
