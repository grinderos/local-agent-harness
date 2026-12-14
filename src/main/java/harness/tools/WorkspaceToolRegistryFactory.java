package harness.tools;

import harness.application.approval.ApprovalHandler;
import harness.execution.CommandExecutor;
import harness.tools.building.MavenTool;
import harness.tools.files.read.ListDirectoryTool;
import harness.tools.files.read.ReadFileTool;
import harness.tools.files.read.SearchFilesTool;
import harness.tools.files.read.SearchInFilesTool;
import harness.tools.files.write.ApplyPatchTool;
import harness.tools.files.write.CreateFileTool;
import harness.tools.files.write.DeleteFileTool;
import harness.tools.files.write.WriteFileTool;
import harness.tools.git.GitDiffTool;
import harness.tools.git.GitStatusTool;
import harness.workspace.WorkspacePathResolver;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/** Builds a tool registry bound to one session workspace and the shared approval port. */
public final class WorkspaceToolRegistryFactory {

    private final CommandExecutor commandExecutor;
    private final ApprovalHandler approvalHandler;

    public WorkspaceToolRegistryFactory(CommandExecutor commandExecutor, ApprovalHandler approvalHandler) {
        this.commandExecutor = Objects.requireNonNull(commandExecutor, "Command executor must not be null");
        this.approvalHandler = Objects.requireNonNull(approvalHandler, "Approval handler must not be null");
    }

    public ToolRegistry create(Path workspace) {
        Objects.requireNonNull(workspace, "Workspace must not be null");
        Path normalizedWorkspace = workspace.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalizedWorkspace)) {
            throw new IllegalArgumentException("Workspace must be an existing directory: " + normalizedWorkspace);
        }
        WorkspacePathResolver pathResolver = new WorkspacePathResolver(normalizedWorkspace);

        return new ToolRegistry(List.of(
                new ListDirectoryTool(pathResolver),
                new ReadFileTool(pathResolver),
                new SearchFilesTool(pathResolver),
                new SearchInFilesTool(pathResolver),
                new CreateFileTool(pathResolver),
                new WriteFileTool(pathResolver),
                new ApplyPatchTool(pathResolver),
                DeleteFileTool.withApprovalHandler(pathResolver, approvalHandler),
                new MavenTool(pathResolver, commandExecutor, approvalHandler),
                new GitStatusTool(pathResolver, commandExecutor),
                new GitDiffTool(pathResolver, commandExecutor)
        ));
    }
}
