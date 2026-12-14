package harness.tools.files.write;

import harness.application.approval.ApprovalRequest;
import harness.application.approval.ApprovalType;
import harness.workspace.WorkspacePathResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeleteFileToolApprovalHandlerTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldPassStructuredApprovalRequestBeforeDeleting() throws IOException {
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));
        Path file = Files.writeString(workspace.resolve("Example.java"), "class Example {}");
        AtomicReference<ApprovalRequest> captured = new AtomicReference<>();

        DeleteFileTool tool = DeleteFileTool.withApprovalHandler(
                new WorkspacePathResolver(workspace),
                request -> {
                    captured.set(request);
                    return true;
                }
        );

        tool.execute(Map.of("path", "Example.java"));

        assertFalse(Files.exists(file));
        assertEquals(ApprovalType.DELETE_FILE, captured.get().type());
        assertEquals("Example.java", captured.get().details().get("path"));
    }

    @Test
    void shouldNotDeleteFileWhenSharedApprovalHandlerRejects() throws IOException {
        Path workspace = Files.createDirectory(tempDir.resolve("workspace"));
        Path file = Files.writeString(workspace.resolve("Example.java"), "class Example {}");

        DeleteFileTool tool = DeleteFileTool.withApprovalHandler(
                new WorkspacePathResolver(workspace),
                request -> false
        );

        String result = tool.execute(Map.of("path", "Example.java"));

        assertTrue(Files.exists(file));
        assertTrue(result.contains("Deletion cancelled by user"));
    }
}
