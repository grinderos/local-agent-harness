package harness.application.task;

import harness.agent.event.AgentExecutionEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static harness.application.task.TaskExecutionReport.CompletionReason;
import static harness.application.task.TaskExecutionReport.Phase;
import static harness.application.task.TaskExecutionReport.ToolOutcome;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskExecutionRecorderScopeExtensionTest {

    @Test
    void shouldAuditADeclinedScopeExtensionAsApprovalRejectedWithoutRetainingRawPaths() {
        Instant startedAt = Instant.now();
        TaskExecutionRecorder recorder = new TaskExecutionRecorder(startedAt);
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_STARTED,
                "scope-1", "request_scope_extension", "paths=[secret-config/application.yml]",
                "{paths=[secret-config/application.yml]}", null, false, startedAt.plusMillis(1)));
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_COMPLETED,
                "scope-1", "request_scope_extension", "paths=[secret-config/application.yml]",
                "{paths=[secret-config/application.yml]}",
                "Scope extension rejected by user. No additional files were authorized.",
                true, startedAt.plusMillis(20)));

        TaskExecutionReport report = recorder.finish(TaskState.COMPLETED, null);

        assertEquals(CompletionReason.PARTIAL_SUCCESS, report.completionReason());
        assertEquals(ToolOutcome.APPROVAL_REJECTED, report.toolExecutions().getFirst().outcome());
        assertTrue(report.attentionItems().getFirst().contains("approval was declined"));
        assertFalse(report.toString().contains("secret-config"));
    }

    private AgentExecutionEvent event(
            AgentExecutionEvent.Type type,
            String toolCallId,
            String toolName,
            String summary,
            String arguments,
            String result,
            boolean successful,
            Instant occurredAt
    ) {
        return new AgentExecutionEvent(
                null, type, 1, 5, toolCallId, toolName, summary, arguments, result, successful, occurredAt);
    }
}
