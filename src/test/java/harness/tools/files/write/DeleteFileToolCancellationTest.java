package harness.tools.files.write;

import harness.application.approval.ApprovalHandler;
import harness.cancellation.CancellationToken;
import harness.cancellation.TaskCancelledException;
import harness.workspace.WorkspacePathResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeleteFileToolCancellationTest {

    @TempDir
    Path workspace;

    @Test
    void shouldNotDeleteFileWhenCancellationArrivesDuringApproval() throws Exception {
        Path target = workspace.resolve("keep-me.txt");
        Files.writeString(target, "important data");
        CancellationToken token = new CancellationToken();
        ApprovalHandler approveAfterCancellation = request -> {
            token.cancel("cancel while approval is open");
            return true;
        };
        DeleteFileTool tool = DeleteFileTool.withApprovalHandler(
                new WorkspacePathResolver(workspace), approveAfterCancellation);

        assertThrows(TaskCancelledException.class,
                () -> tool.execute(Map.of("path", "keep-me.txt"), token));
        assertTrue(Files.exists(target));
    }
}
