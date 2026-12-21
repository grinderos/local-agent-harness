package harness.tools;

import harness.application.approval.ApprovalHandler;
import harness.config.RunMode;
import harness.execution.CommandExecutor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkspaceToolRegistryFactoryScopeExtensionTest {

    @TempDir
    Path workspace;

    @Test
    void shouldExposeScopeExtensionOnlyForScopedAgentExecutionWithCommitter() {
        CommandExecutor unusedExecutor = (command, directory, timeout) -> {
            throw new AssertionError("No command execution is expected in this registry test");
        };
        WorkspaceToolRegistryFactory factory = new WorkspaceToolRegistryFactory(
                unusedExecutor, ApprovalHandler.denyAll());

        ToolRegistry registry = factory.createScoped(
                workspace,
                List.of("src/main/java/demo/Service.java"),
                request -> true,
                (paths, reason) -> { }
        );
        ToolRegistry compatibilityRegistry = factory.createScoped(
                workspace, List.of("src/main/java/demo/Service.java"));

        assertTrue(definitions(registry, RunMode.AGENT).contains("request_scope_extension"));
        assertFalse(definitions(registry, RunMode.PLAN).contains("request_scope_extension"));
        assertFalse(definitions(registry, RunMode.CHAT).contains("request_scope_extension"));
        assertFalse(definitions(compatibilityRegistry, RunMode.AGENT).contains("request_scope_extension"),
                "A registry without a durable extension committer must fail closed");
    }

    @Test
    void scopeExtensionCapabilityMustBeAgentOnly() {
        assertTrue(ToolPolicy.forMode(RunMode.AGENT).allows(ToolCapability.REQUEST_SCOPE_EXTENSION));
        assertFalse(ToolPolicy.forMode(RunMode.PLAN).allows(ToolCapability.REQUEST_SCOPE_EXTENSION));
        assertFalse(ToolPolicy.forMode(RunMode.CHAT).allows(ToolCapability.REQUEST_SCOPE_EXTENSION));
        assertSame(ToolCapability.REQUEST_SCOPE_EXTENSION, ToolCapability.forToolName("request_scope_extension"));
    }

    private List<String> definitions(ToolRegistry registry, RunMode mode) {
        return registry.getDefinitions(ToolPolicy.forMode(mode)).stream()
                .map(definition -> definition.function().name())
                .toList();
    }
}
