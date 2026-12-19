package harness.workspace;

import harness.agent.planning.AgentPlan;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Enforces the exact file paths authorized by an approved Agent plan. */
public final class WorkspaceChangeScope {

    private final WorkspacePathResolver pathResolver;
    private final Set<Path> allowedFiles = new HashSet<>();
    private final Set<String> allowedFileLabels = new HashSet<>();

    public WorkspaceChangeScope(WorkspacePathResolver pathResolver, Collection<String> allowedFileChanges) {
        this.pathResolver = Objects.requireNonNull(pathResolver, "Path resolver must not be null");
        Objects.requireNonNull(allowedFileChanges, "Allowed file changes must not be null");
        if (allowedFileChanges.size() > AgentPlan.MAX_ALLOWED_FILES) {
            throw new IllegalArgumentException(
                    "Approved file scope must not exceed " + AgentPlan.MAX_ALLOWED_FILES + " files");
        }

        for (String value : allowedFileChanges) {
            Path relative = normalizeAllowedPath(value);
            if (!allowedFiles.add(relative)) {
                throw new IllegalArgumentException("Duplicate allowed file path: " + value);
            }
            allowedFileLabels.add(toPortablePath(relative));
        }
    }

    /** Resolves the requested path through the same real-path checks as the underlying file tool. */
    public synchronized void requireAllowed(String toolName, String requestedPath) {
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
            String path = toPortablePath(relative);
            String allowed = allowedFileLabels.isEmpty()
                    ? "none"
                    : String.join(", ", allowedFileLabels.stream().sorted().toList());
            throw new SecurityException("File change is outside the approved plan scope: " + path
                    + ". Files authorized by the approved plan: " + allowed
                    + ". Request a revised plan before changing additional files.");
        }
    }

    /**
     * Validates requested additions without changing the active scope. Returned paths are canonical,
     * workspace-relative paths matching the resolution used by the write tools.
     */
    public synchronized List<String> validateAdditionalPaths(Collection<String> additionalPaths) {
        Objects.requireNonNull(additionalPaths, "Additional paths must not be null");
        if (additionalPaths.isEmpty()) {
            throw new IllegalArgumentException("At least one additional path must be supplied");
        }
        if (additionalPaths.size() > AgentPlan.MAX_ALLOWED_FILES - allowedFiles.size()) {
            throw new IllegalArgumentException("Scope extension exceeds the maximum of "
                    + AgentPlan.MAX_ALLOWED_FILES + " authorized files");
        }

        Set<Path> requested = new HashSet<>();
        List<String> normalizedPaths = new ArrayList<>(additionalPaths.size());
        for (String value : additionalPaths) {
            Path lexicalPath = normalizeAllowedPath(value);
            String portablePath = toPortablePath(lexicalPath);
            Path resolved = resolveScopePath(portablePath);
            Path relative = pathResolver.getWorkspaceRoot().relativize(resolved).normalize();

            if (allowedFiles.contains(relative)) {
                throw new IllegalArgumentException(
                        "File is already present in the approved scope: " + toPortablePath(relative));
            }
            if (!requested.add(relative)) {
                throw new IllegalArgumentException(
                        "Duplicate additional file path: " + toPortablePath(relative));
            }
            normalizedPaths.add(toPortablePath(relative));
        }
        return List.copyOf(normalizedPaths);
    }

    /**
     * Applies an approved extension. The audit/persistence callback runs only after a second validation
     * and before the mutable enforcement set is changed. If persistence fails, the scope stays unchanged.
     */
    public synchronized List<String> extendAfterApproval(
            Collection<String> additionalPaths,
            Runnable auditCommit
    ) {
        Objects.requireNonNull(auditCommit, "Scope extension audit callback must not be null");
        List<String> normalizedPaths = validateAdditionalPaths(additionalPaths);
        List<Path> relativePaths = normalizedPaths.stream().map(Path::of).toList();

        auditCommit.run();
        for (int index = 0; index < relativePaths.size(); index++) {
            Path relative = relativePaths.get(index);
            allowedFiles.add(relative);
            allowedFileLabels.add(normalizedPaths.get(index));
        }
        return normalizedPaths;
    }

    public synchronized int allowedFileCount() {
        return allowedFiles.size();
    }

    private Path resolveScopePath(String workspaceRelativePath) {
        Path candidate = pathResolver.getWorkspaceRoot().resolve(workspaceRelativePath).normalize();
        if (Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
            Path resolved = pathResolver.resolveExisting(workspaceRelativePath);
            if (!Files.isRegularFile(resolved, LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalArgumentException("Scope entries must be regular files: " + workspaceRelativePath);
            }
            return resolved;
        }
        return pathResolver.resolveForCreation(workspaceRelativePath);
    }

    private Path normalizeAllowedPath(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Allowed file path must not be empty");
        }
        String portable = value.trim().replace('\\', '/');
        if (portable.length() > 512) {
            throw new IllegalArgumentException("Allowed file path must not exceed 512 characters: " + value);
        }
        if (portable.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Allowed file path must not contain control characters");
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

    private String toPortablePath(Path path) {
        return path.toString().replace('\\', '/');
    }
}
