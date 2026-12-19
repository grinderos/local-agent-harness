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
import harness.workspace.WorkspaceChangeScope;
import harness.workspace.WorkspacePathResolver;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/** Builds a registry bound to one workspace and an application-level approval port. */
public final class WorkspaceToolRegistryFactory {

    private final CommandExecutor commandExecutor;
    private final ApprovalHandler approvalHandler;

    public WorkspaceToolRegistryFactory(CommandExecutor commandExecutor, ApprovalHandler approvalHandler) {
        this.commandExecutor = Objects.requireNonNull(commandExecutor, "Command executor must not be null");
        this.approvalHandler = Objects.requireNonNull(approvalHandler, "Approval handler must not be null");
    }

    /** Creates a registry using the factory's default approval handler. */
    public ToolRegistry create(Path workspace) {
        return createInternal(workspace, approvalHandler, null, null);
    }

    /** Creates a registry using a task-scoped approval handler, for example one that pauses task-time accounting. */
    public ToolRegistry create(Path workspace, ApprovalHandler taskApprovalHandler) {
        return createInternal(workspace, taskApprovalHandler, null, null);
    }

    /** Creates a scoped Agent registry using the factory's default approval handler. */
    public ToolRegistry createScoped(Path workspace, Collection<String> allowedFileChanges) {
        return create(workspace, approvalHandler, allowedFileChanges);
    }

    /** Task-scoped approval + approved file-change scope. */
    public ToolRegistry create(
            Path workspace,
            ApprovalHandler taskApprovalHandler,
            Collection<String> allowedFileChanges
    ) {
        return create(workspace, taskApprovalHandler, allowedFileChanges, null);
    }

    /**
     * Creates an Agent registry with dynamic scope extension. The extension tool is registered only when
     * an application-layer committer is supplied, so compatibility callers cannot grant unpersisted scope.
     */
    public ToolRegistry create(
            Path workspace,
            ApprovalHandler taskApprovalHandler,
            Collection<String> allowedFileChanges,
            ScopeExtensionCommitter extensionCommitter
    ) {
        Objects.requireNonNull(taskApprovalHandler, "Approval handler must not be null");
        Objects.requireNonNull(allowedFileChanges, "Allowed file changes must not be null");
        WorkspacePathResolver pathResolver = createPathResolver(workspace);
        WorkspaceChangeScope changeScope = new WorkspaceChangeScope(pathResolver, allowedFileChanges);
        return createInternal(pathResolver, taskApprovalHandler, changeScope, extensionCommitter);
    }

    /** Creates a scoped registry with dynamic scope extension using the supplied task approval port. */
    public ToolRegistry createScoped(
            Path workspace,
            Collection<String> allowedFileChanges,
            ApprovalHandler taskApprovalHandler,
            ScopeExtensionCommitter extensionCommitter
    ) {
        return create(workspace, taskApprovalHandler, allowedFileChanges,
                Objects.requireNonNull(extensionCommitter, "Scope extension committer must not be null"));
    }

    private ToolRegistry createInternal(
            Path workspace,
            ApprovalHandler taskApprovalHandler,
            WorkspaceChangeScope changeScope,
            ScopeExtensionCommitter extensionCommitter
    ) {
        return createInternal(createPathResolver(workspace), taskApprovalHandler, changeScope, extensionCommitter);
    }

    private ToolRegistry createInternal(
            WorkspacePathResolver pathResolver,
            ApprovalHandler taskApprovalHandler,
            WorkspaceChangeScope changeScope,
            ScopeExtensionCommitter extensionCommitter
    ) {
        Objects.requireNonNull(taskApprovalHandler, "Approval handler must not be null");

        List<AgentTool> tools = new ArrayList<>();
        tools.add(new ListDirectoryTool(pathResolver));
        tools.add(new ReadFileTool(pathResolver));
        tools.add(new SearchFilesTool(pathResolver));
        tools.add(new SearchInFilesTool(pathResolver));

        AgentTool createFile = new CreateFileTool(pathResolver);
        AgentTool writeFile = new WriteFileTool(pathResolver);
        AgentTool applyPatch = new ApplyPatchTool(pathResolver);
        AgentTool deleteFile = DeleteFileTool.withApprovalHandler(pathResolver, taskApprovalHandler);

        if (changeScope == null) {
            tools.add(createFile);
            tools.add(writeFile);
            tools.add(applyPatch);
            tools.add(deleteFile);
        } else {
            tools.add(new ScopedWorkspaceWriteTool(createFile, changeScope));
            tools.add(new ScopedWorkspaceWriteTool(writeFile, changeScope));
            tools.add(new ScopedWorkspaceWriteTool(applyPatch, changeScope));
            tools.add(new ScopedWorkspaceWriteTool(deleteFile, changeScope));
            if (extensionCommitter != null) {
                tools.add(new RequestScopeExtensionTool(changeScope, taskApprovalHandler, extensionCommitter));
            }
        }

        tools.add(new MavenTool(pathResolver, commandExecutor, taskApprovalHandler));
        tools.add(new GitStatusTool(pathResolver, commandExecutor));
        tools.add(new GitDiffTool(pathResolver, commandExecutor));
        return new ToolRegistry(tools);
    }

    private WorkspacePathResolver createPathResolver(Path workspace) {
        Objects.requireNonNull(workspace, "Workspace must not be null");
        Path normalizedWorkspace = workspace.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalizedWorkspace)) {
            throw new IllegalArgumentException("Workspace must be an existing directory: " + normalizedWorkspace);
        }
        return new WorkspacePathResolver(normalizedWorkspace);
    }
}
