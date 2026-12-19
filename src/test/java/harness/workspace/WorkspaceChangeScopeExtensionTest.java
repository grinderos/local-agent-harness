package harness.workspace;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkspaceChangeScopeExtensionTest {

    @TempDir
    Path workspace;

    @Test
    void shouldAddValidatedPathsOnlyAfterAuditCommit() throws Exception {
        Files.createFile(workspace.resolve("current.txt"));
        Files.createFile(workspace.resolve("additional.txt"));
        WorkspaceChangeScope scope = new WorkspaceChangeScope(
                new WorkspacePathResolver(workspace), List.of("current.txt"));

        List<String> validated = scope.validateAdditionalPaths(List.of("additional.txt"));

        assertEquals(List.of("additional.txt"), validated);
        assertEquals(1, scope.allowedFileCount());
        assertThrows(SecurityException.class, () -> scope.requireAllowed("write_file", "additional.txt"));

        AtomicBoolean persisted = new AtomicBoolean();
        List<String> committed = scope.extendAfterApproval(validated, () -> persisted.set(true));

        assertTrue(persisted.get());
        assertEquals(List.of("additional.txt"), committed);
        assertEquals(2, scope.allowedFileCount());
        scope.requireAllowed("write_file", "additional.txt");
    }

    @Test
    void shouldKeepScopeUnchangedWhenAuditCommitFails() throws Exception {
        Files.createFile(workspace.resolve("additional.txt"));
        WorkspaceChangeScope scope = new WorkspaceChangeScope(
                new WorkspacePathResolver(workspace), List.of("current.txt"));

        assertThrows(IllegalStateException.class, () -> scope.extendAfterApproval(
                List.of("additional.txt"),
                () -> { throw new IllegalStateException("session persistence failed"); }
        ));

        assertEquals(1, scope.allowedFileCount());
        assertThrows(SecurityException.class, () -> scope.requireAllowed("write_file", "additional.txt"));
    }

    @Test
    void shouldRejectDuplicateAndAlreadyAuthorizedPaths() throws Exception {
        Files.createFile(workspace.resolve("current.txt"));
        Files.createFile(workspace.resolve("additional.txt"));
        WorkspaceChangeScope scope = new WorkspaceChangeScope(
                new WorkspacePathResolver(workspace), List.of("current.txt"));

        assertThrows(IllegalArgumentException.class,
                () -> scope.validateAdditionalPaths(List.of("additional.txt", "additional.txt")));
        assertThrows(IllegalArgumentException.class,
                () -> scope.validateAdditionalPaths(List.of("current.txt")));
        assertEquals(1, scope.allowedFileCount());
    }

    @Test
    void shouldRejectPathsOutsideWorkspaceAndPathsThatAreNotFiles() throws Exception {
        Files.createDirectory(workspace.resolve("directory"));
        WorkspaceChangeScope scope = new WorkspaceChangeScope(
                new WorkspacePathResolver(workspace), List.of("current.txt"));

        for (String invalid : List.of("../outside.txt", ".git/config", "src/*.java", "C:/outside.txt")) {
            assertThrows(IllegalArgumentException.class,
                    () -> scope.validateAdditionalPaths(List.of(invalid)), invalid);
        }
        assertThrows(IllegalArgumentException.class,
                () -> scope.validateAdditionalPaths(List.of("directory")));
        assertThrows(RuntimeException.class,
                () -> scope.validateAdditionalPaths(List.of("missing-parent/new.txt")));
        assertEquals(1, scope.allowedFileCount());
    }

    @Test
    void shouldEnforceTheMaximumTotalFileCount() {
        List<String> initialScope = new ArrayList<>();
        for (int index = 0; index < 32; index++) {
            initialScope.add("src/File" + index + ".java");
        }
        WorkspaceChangeScope scope = new WorkspaceChangeScope(
                new WorkspacePathResolver(workspace), initialScope);

        assertThrows(IllegalArgumentException.class,
                () -> scope.validateAdditionalPaths(List.of("src/Additional.java")));
        assertEquals(32, scope.allowedFileCount());
    }

    @Test
    void shouldRejectControlCharactersInRequestedPaths() {
        WorkspaceChangeScope scope = new WorkspaceChangeScope(
                new WorkspacePathResolver(workspace), List.of("current.txt"));

        assertThrows(IllegalArgumentException.class,
                () -> scope.validateAdditionalPaths(List.of("extra\nfile.txt")));
        assertFalse(scope.allowedFileCount() > 1);
    }
}
