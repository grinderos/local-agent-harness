package harness.tools;

import harness.application.approval.ApprovalHandler;
import harness.cancellation.CancellationToken;
import harness.execution.CommandExecutor;
import harness.model.FunctionCall;
import harness.model.ToolCall;
import harness.config.RunMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkspaceToolRegistryFactoryTest {

    @TempDir
    Path workspace;

    @Test
    void shouldExposeReadGitAndApprovedMavenToolUnderPlanPolicy() {
        WorkspaceToolRegistryFactory factory = new WorkspaceToolRegistryFactory(
                unusedCommandExecutor(), ApprovalHandler.denyAll()
        );
        ToolRegistry registry = factory.create(workspace);

        List<String> planTools = registry.getDefinitions(ToolPolicy.forMode(RunMode.PLAN))
                .stream().map(definition -> definition.function().name()).toList();

        assertEquals(List.of(
                "list_directory", "read_file", "search_files", "search_in_files", "maven", "git_status", "git_diff"
        ), planTools);
        assertFalse(planTools.contains("write_file"));
        assertFalse(planTools.contains("delete_file"));
        assertTrue(planTools.contains("maven"));
    }

    @Test
    void shouldRegisterAllWorkspaceToolsForAgentPolicy() {
        WorkspaceToolRegistryFactory factory = new WorkspaceToolRegistryFactory(
                unusedCommandExecutor(), ApprovalHandler.denyAll()
        );
        ToolRegistry registry = factory.create(workspace);

        List<String> tools = registry.getDefinitions(ToolPolicy.forMode(RunMode.AGENT))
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

        assertTrue(registry.getDefinitions(ToolPolicy.forMode(RunMode.CHAT)).isEmpty());
    }

    @Test
    void shouldRejectWorkspaceThatDoesNotExist() {
        WorkspaceToolRegistryFactory factory = new WorkspaceToolRegistryFactory(
                unusedCommandExecutor(), ApprovalHandler.denyAll()
        );

        assertThrows(IllegalArgumentException.class, () -> factory.create(workspace.resolve("missing")));
    }

    @Test
    void shouldAllowWriteOnlyToAPathIncludedInApprovedScope() throws Exception {
        Path calculator = workspace.resolve("Calculator.java");
        Path pom = workspace.resolve("pom.xml");
        Files.writeString(calculator, "class Calculator { int add() { return 1; } }\n");
        Files.writeString(pom, "<project><maven.compiler.release>25</maven.compiler.release></project>\n");

        WorkspaceToolRegistryFactory factory = new WorkspaceToolRegistryFactory(
                unusedCommandExecutor(), ApprovalHandler.denyAll()
        );
        ToolRegistry registry = factory.create(workspace, ApprovalHandler.denyAll(),
                List.of("Calculator.java", "generated.txt"));

        String result = registry.execute(
                toolCall("write", "write_file", Map.of("path", "Calculator.java", "content", "class Calculator {}\n")),
                ToolPolicy.forMode(RunMode.AGENT),
                CancellationToken.none()
        );

        assertTrue(result.contains("File overwritten successfully: Calculator.java"));
        assertEquals("class Calculator {}\n", Files.readString(calculator));
        String createResult = registry.execute(
                toolCall("create", "create_file", Map.of("path", "generated.txt", "content", "generated\n")),
                ToolPolicy.forMode(RunMode.AGENT),
                CancellationToken.none()
        );
        assertTrue(createResult.contains("File created successfully: generated.txt"));
        assertEquals("generated\n", Files.readString(workspace.resolve("generated.txt")));
        assertThrows(SecurityException.class, () -> registry.execute(
                toolCall("pom", "write_file", Map.of("path", "pom.xml", "content", "<project/>\n")),
                ToolPolicy.forMode(RunMode.AGENT),
                CancellationToken.none()
        ));
        assertEquals("<project><maven.compiler.release>25</maven.compiler.release></project>\n",
                Files.readString(pom));
    }

    @Test
    void shouldBlockCreateAndDeleteOutsideApprovedScopeBeforeSideEffectsOrApproval() throws Exception {
        Path protectedFile = workspace.resolve("pom.xml");
        Files.writeString(protectedFile, "<project/>\n");
        AtomicInteger approvalCalls = new AtomicInteger();
        ApprovalHandler approvals = request -> {
            approvalCalls.incrementAndGet();
            return true;
        };
        WorkspaceToolRegistryFactory factory = new WorkspaceToolRegistryFactory(
                unusedCommandExecutor(), approvals
        );
        assertThrows(IllegalArgumentException.class,
                () -> factory.create(workspace, approvals, List.of(".git/config")));
        ToolRegistry registry = factory.create(workspace, approvals, List.of("Calculator.java"));

        assertThrows(SecurityException.class, () -> registry.execute(
                toolCall("create", "create_file", Map.of("path", "created.txt", "content", "no")),
                ToolPolicy.forMode(RunMode.AGENT), CancellationToken.none()
        ));
        assertFalse(Files.exists(workspace.resolve("created.txt")));

        assertThrows(SecurityException.class, () -> registry.execute(
                toolCall("patch", "apply_patch", Map.of(
                        "path", "pom.xml", "old_text", "project", "new_text", "changed")),
                ToolPolicy.forMode(RunMode.AGENT), CancellationToken.none()
        ));
        assertThrows(SecurityException.class, () -> registry.execute(
                toolCall("delete", "delete_file", Map.of("path", "pom.xml")),
                ToolPolicy.forMode(RunMode.AGENT), CancellationToken.none()
        ));
        assertEquals("<project/>\n", Files.readString(protectedFile));
        assertEquals(0, approvalCalls.get(), "Out-of-scope delete must be rejected before requesting approval");
    }

    private static ToolCall toolCall(String id, String name, Map<String, Object> arguments) {
        return new ToolCall(id, new FunctionCall(0, name, arguments));
    }

    private static CommandExecutor unusedCommandExecutor() {
        return (command, directory, timeout) -> {
            throw new AssertionError("Command executor must not run while creating or testing a file registry");
        };
    }
}
