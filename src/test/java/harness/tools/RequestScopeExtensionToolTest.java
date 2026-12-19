package harness.tools;

import harness.application.approval.ApprovalRequest;
import harness.application.approval.ApprovalType;
import harness.workspace.WorkspaceChangeScope;
import harness.workspace.WorkspacePathResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RequestScopeExtensionToolTest {

    @TempDir
    Path workspace;

    @Test
    void shouldRequestAllowAndCommitOnlyTheValidatedPathsAfterApproval() throws Exception {
        Files.createFile(workspace.resolve("additional.txt"));
        WorkspaceChangeScope scope = new WorkspaceChangeScope(
                new WorkspacePathResolver(workspace), List.of("current.txt"));
        AtomicReference<ApprovalRequest> captured = new AtomicReference<>();
        AtomicReference<List<String>> committedPaths = new AtomicReference<>();
        AtomicReference<String> committedReason = new AtomicReference<>();
        RequestScopeExtensionTool tool = new RequestScopeExtensionTool(
                scope,
                request -> {
                    captured.set(request);
                    return true;
                },
                (paths, reason) -> {
                    committedPaths.set(paths);
                    committedReason.set(reason);
                }
        );

        String result = tool.execute(Map.of(
                "paths", List.of("additional.txt"),
                "reason", "The approved change requires updating its companion file."
        ));

        assertEquals(ApprovalType.EXTEND_FILE_SCOPE, captured.get().type());
        assertEquals("ALLOW", captured.get().type().confirmationToken());
        assertTrue(captured.get().details().get("paths").contains("additional.txt"));
        assertEquals("1", captured.get().details().get("currentFileCount"));
        assertEquals(List.of("additional.txt"), committedPaths.get());
        assertEquals("The approved change requires updating its companion file.", committedReason.get());
        assertTrue(result.contains("Scope extension approved"));
        assertEquals(2, scope.allowedFileCount());
        scope.requireAllowed("write_file", "additional.txt");
    }

    @Test
    void shouldNotChangeRuntimeScopeOrCommitAuditWhenUserRejects() throws Exception {
        Files.createFile(workspace.resolve("additional.txt"));
        WorkspaceChangeScope scope = new WorkspaceChangeScope(
                new WorkspacePathResolver(workspace), List.of("current.txt"));
        AtomicInteger commits = new AtomicInteger();
        RequestScopeExtensionTool tool = new RequestScopeExtensionTool(
                scope, request -> false, (paths, reason) -> commits.incrementAndGet());

        String result = tool.execute(Map.of(
                "paths", List.of("additional.txt"),
                "reason", "Need to update the companion file."
        ));

        assertTrue(result.startsWith("Scope extension rejected by user."));
        assertEquals(0, commits.get());
        assertEquals(1, scope.allowedFileCount());
        assertThrows(SecurityException.class, () -> scope.requireAllowed("write_file", "additional.txt"));
    }

    @Test
    void shouldValidateTheWholeRequestBeforeAskingForApproval() throws Exception {
        Files.createFile(workspace.resolve("additional.txt"));
        WorkspaceChangeScope scope = new WorkspaceChangeScope(
                new WorkspacePathResolver(workspace), List.of("current.txt"));
        AtomicInteger approvalCalls = new AtomicInteger();
        RequestScopeExtensionTool tool = new RequestScopeExtensionTool(
                scope, request -> {
                    approvalCalls.incrementAndGet();
                    return true;
                }, (paths, reason) -> { });

        assertThrows(IllegalArgumentException.class, () -> tool.execute(Map.of(
                "paths", List.of("additional.txt", "../outside.txt"),
                "reason", "Need an extra file."
        )));
        assertThrows(IllegalArgumentException.class, () -> tool.execute(Map.of(
                "paths", List.of("additional.txt"),
                "reason", "   "
        )));

        assertEquals(0, approvalCalls.get());
        assertEquals(1, scope.allowedFileCount());
    }

    @Test
    void shouldRefuseExtensionsWhenTheActiveScopeAlreadyContainsThirtyTwoFiles() {
        List<String> paths = java.util.stream.IntStream.range(0, 32)
                .mapToObj(index -> "src/File" + index + ".java")
                .toList();
        WorkspaceChangeScope scope = new WorkspaceChangeScope(new WorkspacePathResolver(workspace), paths);
        AtomicInteger approvalCalls = new AtomicInteger();
        RequestScopeExtensionTool tool = new RequestScopeExtensionTool(
                scope, request -> {
                    approvalCalls.incrementAndGet();
                    return true;
                }, (additional, reason) -> { });

        assertThrows(IllegalArgumentException.class, () -> tool.execute(Map.of(
                "paths", List.of("src/Additional.java"),
                "reason", "Need one more file."
        )));
        assertEquals(0, approvalCalls.get());
        assertEquals(32, scope.allowedFileCount());
    }
}
