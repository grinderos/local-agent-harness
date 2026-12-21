package harness.tools.building;

import harness.application.approval.ApprovalRequest;
import harness.application.approval.ApprovalType;
import harness.common.StubCommandExecutor;
import harness.execution.CommandExecutor;
import harness.tools.ToolExecutionRejectedException;
import harness.workspace.WorkspacePathResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MavenToolTest {

    @TempDir
    Path tempDir;

    private StubCommandExecutor commandExecutor;
    private MavenTool tool;

    @BeforeEach
    void setUp() {
        WorkspacePathResolver pathResolver = new WorkspacePathResolver(tempDir);
        commandExecutor = new StubCommandExecutor("BUILD SUCCESS");
        tool = new MavenTool(pathResolver, commandExecutor, request -> true);
    }

    @Test
    void shouldRequestApprovalBeforeExecutingMavenCommandAndWarnAboutWorkspaceSideEffects() {
        AtomicReference<ApprovalRequest> captured = new AtomicReference<>();
        MavenTool approvingTool = new MavenTool(
                new WorkspacePathResolver(tempDir),
                commandExecutor,
                request -> {
                    assertEquals(0, commandExecutor.getCalls(), "Maven must not start before approval");
                    captured.set(request);
                    return true;
                }
        );

        approvingTool.execute(Map.of("goal", "test", "timeout_seconds", 45));

        assertEquals(ApprovalType.RUN_MAVEN, captured.get().type());
        assertEquals("test", captured.get().details().get("goal"));
        assertTrue(captured.get().details().get("command").contains("test"));
        assertEquals("45 seconds", captured.get().details().get("timeout"));
        assertTrue(captured.get().details().get("sideEffectsWarning").contains("plugins"));
        assertTrue(captured.get().details().get("sideEffectsWarning").contains("modify files"));
        assertTrue(approvingTool.definition().function().description().contains("explicit user RUN approval"));
        assertTrue(approvingTool.definition().function().description().contains("target/"));
        assertEquals(1, commandExecutor.getCalls());
    }

    @Test
    void shouldNotExecuteMavenWhenApprovalIsRejected() {
        MavenTool rejectingTool = new MavenTool(
                new WorkspacePathResolver(tempDir),
                commandExecutor,
                request -> false
        );

        ToolExecutionRejectedException exception = assertThrows(
                ToolExecutionRejectedException.class,
                () -> rejectingTool.execute(Map.of("goal", "test"))
        );

        assertTrue(exception.getMessage().contains("cancelled"));
        assertEquals(0, commandExecutor.getCalls());
    }

    @Test
    void shouldDenyExecutionWhenNoApprovalHandlerWasConfigured() {
        MavenTool denyByDefault = new MavenTool(new WorkspacePathResolver(tempDir), commandExecutor);

        ToolExecutionRejectedException exception = assertThrows(
                ToolExecutionRejectedException.class,
                () -> denyByDefault.execute(Map.of("goal", "compile"))
        );

        assertTrue(exception.getMessage().contains("cancelled"));
        assertEquals(0, commandExecutor.getCalls());
    }

    @Test
    void shouldRunCompileAndReturnSuccess() {
        commandExecutor.setResult(new CommandExecutor.Result(0, "[INFO] BUILD SUCCESS", false, false));
        String result = tool.execute(Map.of("goal", "compile"));

        assertTrue(result.contains("BUILD SUCCESS"));
        assertTrue(result.contains("[INFO] BUILD SUCCESS"));
        assertTrue(String.join(" ", commandExecutor.getCommand()).contains("compile"));
        assertEquals(tempDir, commandExecutor.getWorkingDirectory());
        assertEquals(Duration.ofSeconds(300), commandExecutor.getTimeout());
        assertEquals(1, commandExecutor.getCalls());
    }

    @Test
    void shouldRunSpecificTestClass() {
        String testClass = "store.order.service.business.PaymentServiceImplTest";
        commandExecutor.setResult(new CommandExecutor.Result(0, "Tests run: 1, Failures: 0", false, false));
        String result = tool.execute(Map.of("goal", "test", "test_class", testClass));

        assertTrue(result.contains("BUILD SUCCESS"));
        assertTrue(String.join(" ", commandExecutor.getCommand()).contains("-Dtest=" + testClass));
        assertTrue(String.join(" ", commandExecutor.getCommand()).contains("test"));
    }

    @Test
    void shouldRunCleanBeforeSelectedGoal() {
        commandExecutor.setResult(new CommandExecutor.Result(0, "BUILD SUCCESS", false, false));
        tool.execute(Map.of("goal", "test", "clean", true));
        assertTrue(String.join(" ", commandExecutor.getCommand()).contains("clean test"));
    }

    @Test
    void shouldReturnFailureOutputWhenMavenFails() {
        commandExecutor.setResult(new CommandExecutor.Result(1, "[ERROR] Compilation failure", false, false));
        String result = tool.execute(Map.of("goal", "compile"));
        assertTrue(result.contains("BUILD FAILED"));
        assertTrue(result.contains("Exit code: 1"));
        assertTrue(result.contains("Compilation failure"));
    }

    @Test
    void shouldReportTimeout() {
        commandExecutor.setResult(new CommandExecutor.Result(-1, "Build started...", true, false));
        String result = tool.execute(Map.of("goal", "test", "timeout_seconds", 30));
        assertTrue(result.contains("TIMEOUT"));
        assertTrue(result.contains("30 seconds"));
    }

    @Test
    void shouldRejectUnsupportedGoal() {
        assertThrows(IllegalArgumentException.class, () -> tool.execute(Map.of("goal", "exec:java")));
        assertEquals(0, commandExecutor.getCalls());
    }

    @Test
    void shouldRejectInvalidTestClass() {
        assertThrows(IllegalArgumentException.class, () -> tool.execute(Map.of(
                "goal", "test", "test_class", "Test; del *"
        )));
        assertEquals(0, commandExecutor.getCalls());
    }

    @Test
    void shouldRejectTestClassWithNonTestGoal() {
        assertThrows(IllegalArgumentException.class, () -> tool.execute(Map.of(
                "goal", "compile", "test_class", "ExampleTest"
        )));
        assertEquals(0, commandExecutor.getCalls());
    }

    @Test
    void shouldRejectTimeoutOutsideAllowedRange() {
        for (Integer timeout : List.of(0, 601)) {
            assertThrows(IllegalArgumentException.class,
                    () -> tool.execute(Map.of("goal", "test", "timeout_seconds", timeout)));
        }
        assertEquals(0, commandExecutor.getCalls());
    }

    @Test
    void shouldRejectFractionalTimeout() {
        assertThrows(IllegalArgumentException.class,
                () -> tool.execute(Map.of("goal", "test", "timeout_seconds", 1.5)));
        assertEquals(0, commandExecutor.getCalls());
    }

    @Test
    void shouldRejectInvalidCleanArgument() {
        assertThrows(IllegalArgumentException.class,
                () -> tool.execute(Map.of("goal", "test", "clean", "true")));
        assertEquals(0, commandExecutor.getCalls());
    }

    @Test
    void shouldRejectNullArguments() {
        assertThrows(IllegalArgumentException.class, () -> tool.execute(null));
        assertEquals(0, commandExecutor.getCalls());
    }
}
