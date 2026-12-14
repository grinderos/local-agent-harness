package harness.tools.files.write;

import harness.application.approval.ApprovalHandler;
import harness.application.approval.ApprovalRequest;
import harness.model.FunctionDefinition;
import harness.model.ToolDefinition;
import harness.tools.AgentTool;
import harness.workspace.WorkspacePathResolver;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Deletes one regular file inside the workspace after host approval. */
public class DeleteFileTool implements AgentTool {

    private static final ToolDefinition DEFINITION =
            new ToolDefinition(
                    "function",
                    new FunctionDefinition(
                            "delete_file",
                            "Delete one regular file inside the workspace. " +
                            "Directories and symbolic links cannot be deleted. " +
                            "Deletion always requires approval from the host application.",
                            Map.of(
                                    "type", "object",
                                    "properties", Map.of(
                                            "path", Map.of(
                                                    "type", "string",
                                                    "description", "Path of the file to delete"
                                            )
                                    ),
                                    "required", List.of("path")
                            )
                    )
            );

    private final WorkspacePathResolver pathResolver;
    private final ApprovalHandler approvalHandler;

    /**
     * Legacy constructor retained so existing deletion tests/callers remain source-compatible.
     * New application wiring should use {@link #withApprovalHandler(WorkspacePathResolver, ApprovalHandler)}.
     */
    @Deprecated(forRemoval = false)
    public DeleteFileTool(WorkspacePathResolver pathResolver, DeletionApproval deletionApproval) {
        this(pathResolver, adaptLegacyApproval(deletionApproval), true);
    }

    private DeleteFileTool(
            WorkspacePathResolver pathResolver,
            ApprovalHandler approvalHandler,
            boolean ignored
    ) {
        this.pathResolver = Objects.requireNonNull(pathResolver, "Path resolver must not be null");
        this.approvalHandler = Objects.requireNonNull(approvalHandler, "Approval handler must not be null");
    }

    /** Creates the tool with the shared application-level approval port. */
    public static DeleteFileTool withApprovalHandler(
            WorkspacePathResolver pathResolver,
            ApprovalHandler approvalHandler
    ) {
        return new DeleteFileTool(pathResolver, approvalHandler, true);
    }

    private static ApprovalHandler adaptLegacyApproval(DeletionApproval deletionApproval) {
        Objects.requireNonNull(deletionApproval, "Deletion approval must not be null");
        return request -> deletionApproval.confirm(request.details().get("path"));
    }

    /** @deprecated Use the application-level {@link ApprovalHandler}. */
    @Deprecated(forRemoval = false)
    @FunctionalInterface
    public interface DeletionApproval {
        boolean confirm(String relativePath);
    }

    @Override
    public ToolDefinition definition() {
        return DEFINITION;
    }

    @Override
    public String execute(Map<String, Object> arguments) {
        String requestedPath = getRequiredString(arguments, "path");

        // Reject links before resolveExisting(), which follows symbolic links.
        rejectSymbolicLinks(requestedPath);

        Path file = pathResolver.resolveExisting(requestedPath);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("Path is not a regular file: " + requestedPath);
        }

        String relativePath = getRelativePath(file);
        if (!approvalHandler.requestApproval(ApprovalRequest.deleteFile(relativePath))) {
            return "Deletion cancelled by user: " + relativePath;
        }

        try {
            Files.delete(file);
            return "File deleted successfully: " + relativePath;
        } catch (IOException exception) {
            throw new UncheckedIOException("Failed to delete file: " + requestedPath, exception);
        }
    }

    private String getRequiredString(Map<String, Object> arguments, String name) {
        Object value = arguments == null ? null : arguments.get(name);
        if (!(value instanceof String stringValue) || stringValue.isBlank()) {
            throw new IllegalArgumentException("Tool argument '" + name + "' must be a non-empty string");
        }
        return stringValue;
    }

    private void rejectSymbolicLinks(String requestedPath) {
        try {
            Path requested = Path.of(requestedPath);
            Path candidate = requested.isAbsolute()
                    ? requested
                    : pathResolver.getWorkspaceRoot().resolve(requested);
            Path normalized = candidate.toAbsolutePath().normalize();
            Path workspaceRoot = pathResolver.getWorkspaceRoot();

            if (!normalized.startsWith(workspaceRoot)) {
                throw new SecurityException("Access outside workspace is not allowed: " + requestedPath);
            }

            Path current = workspaceRoot;
            for (Path part : workspaceRoot.relativize(normalized)) {
                current = current.resolve(part);
                if (Files.isSymbolicLink(current)) {
                    throw new IllegalArgumentException("Symbolic links cannot be deleted: " + requestedPath);
                }
            }
        } catch (InvalidPathException exception) {
            throw new IllegalArgumentException("Invalid path: " + requestedPath, exception);
        }
    }

    private String getRelativePath(Path file) {
        return pathResolver.getWorkspaceRoot()
                .relativize(file)
                .toString()
                .replace('\\', '/');
    }
}
