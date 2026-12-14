package harness.tools;

import harness.application.approval.ApprovalHandler;
import harness.execution.CommandExecutor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WorkspaceToolRegistryFactoryTest {

    @TempDir
    Path workspace;

    @Test
    void shouldExposeOnlyReadAndGitToolsUnderPlanPolicy() {
        WorkspaceToolRegistryFactory factory = new WorkspaceToolRegistryFactory(
                unusedCommandExecutor(), ApprovalHandler.denyAll()
        );
        ToolRegistry registry = factory.create(workspace);

        List<String> planTools = registry.getDefinitions(ToolPolicy.forMode(harness.config.RunMode.PLAN))
                .stream().map(definition -> definition.function().name()).toList();

        assertEquals(List.of(
                "list_directory", "read_file", "search_files", "search_in_files", "git_status", "git_diff"
        ), planTools);
        assertFalse(planTools.contains("write_file"));
        assertFalse(planTools.contains("delete_file"));
        assertFalse(planTools.contains("maven"));
    }

    @Test
    void shouldRegisterAllWorkspaceToolsForAgentPolicy() {
        WorkspaceToolRegistryFactory factory = new WorkspaceToolRegistryFactory(
                unusedCommandExecutor(), ApprovalHandler.denyAll()
        );
        ToolRegistry registry = factory.create(workspace);

        List<String> tools = registry.getDefinitions(ToolPolicy.forMode(harness.config.RunMode.AGENT))
                .stream().map(definition -> definition.function().name()).toList();

        assertEquals(11, tools.size());
        assertTrue(tools.containsAll(List.of(
                "list_directory", "read_file", "search_files", "search_in_files",
                "create_file", "write_file", "apply_patch", "delete_file", "maven",
                "git_status", "git_diff"
        )));
    }

    @Test
    void shouldExposeNoToolsInChatPolicy() {
        WorkspaceToolRegistryFactory factory = new WorkspaceToolRegistryFactory(
                unusedCommandExecutor(), ApprovalHandler.denyAll()
        );
        ToolRegistry registry = factory.create(workspace);

        assertTrue(registry.getDefinitions(ToolPolicy.forMode(harness.config.RunMode.CHAT)).isEmpty());
    }

    @Test
    void shouldRejectWorkspaceThatDoesNotExist() {
        WorkspaceToolRegistryFactory factory = new WorkspaceToolRegistryFactory(
                unusedCommandExecutor(), ApprovalHandler.denyAll()
        );

        assertThrows(IllegalArgumentException.class, () -> factory.create(workspace.resolve("missing")));
    }

    private static CommandExecutor unusedCommandExecutor() {
        return (_, _, _) -> {
            throw new AssertionError("Command executor must not run while creating a registry");
        };
    }
}
