package harness.application.task;

import harness.agent.event.AgentExecutionEvent;
import harness.config.RunMode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static harness.application.task.TaskExecutionReport.CompletionReason;
import static harness.application.task.TaskExecutionReport.Phase;
import static harness.application.task.TaskExecutionReport.ToolOutcome;
import static harness.application.task.TaskExecutionReport.ValidationStatus;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskExecutionReportAggregationTest {

    @Test
    void shouldKeepFailedAttemptInHistoryButClearActiveFailureAfterSameTargetPasses() {
        Instant startedAt = Instant.parse("2020-12-20T10:00:00Z");
        TaskExecutionRecorder recorder = new TaskExecutionRecorder(startedAt);
        recordMaven(recorder, "failed-test", "goal=test", "BUILD FAILED", 1);
        recordMaven(recorder, "passed-test", "goal=test", "BUILD SUCCESS", 2);

        TaskExecutionReport report = recorder.finish(TaskState.COMPLETED, null);

        assertEquals(CompletionReason.SUCCESS, report.completionReason());
        assertEquals(2, report.validations().size(), "The complete validation audit trail must be retained");
        assertEquals(1, report.supersededValidations().size());
        assertEquals(ValidationStatus.FAILED, report.supersededValidations().getFirst().status());
        assertEquals(1, report.latestValidations().size());
        assertEquals(ValidationStatus.PASSED, report.latestValidations().getFirst().status());
        assertTrue(report.attentionItems().isEmpty(), "A superseded failure must not remain active attention");
        assertEquals(ToolOutcome.FAILED, report.toolExecutions().getFirst().outcome(),
                "The original tool attempt remains visible in the audit trail");
    }

    @Test
    void shouldKeepLatestFailureActiveWhenSuccessfulAttemptCameFirst() {
        Instant startedAt = Instant.parse("2020-12-20T10:00:00Z");
        TaskExecutionRecorder recorder = new TaskExecutionRecorder(startedAt);
        recordMaven(recorder, "passed-test", "goal=test", "BUILD SUCCESS", 1);
        recordMaven(recorder, "failed-test", "goal=test", "BUILD FAILED", 2);

        TaskExecutionReport report = recorder.finish(TaskState.COMPLETED, null);

        assertEquals(CompletionReason.PARTIAL_SUCCESS, report.completionReason());
        assertEquals(ValidationStatus.FAILED, report.latestValidations().getFirst().status());
        assertEquals(1, report.supersededValidations().size());
        assertTrue(report.attentionItems().stream().anyMatch(item -> item.contains("BUILD FAILED")));
    }

    @Test
    void shouldNotLetCompilePassSupersedeTestFailure() {
        Instant startedAt = Instant.parse("2020-12-20T10:00:00Z");
        TaskExecutionRecorder recorder = new TaskExecutionRecorder(startedAt);
        recordMaven(recorder, "failed-test", "goal=test", "BUILD FAILED", 1);
        recordMaven(recorder, "passed-compile", "goal=compile", "BUILD SUCCESS", 2);

        TaskExecutionReport report = recorder.finish(TaskState.COMPLETED, null);

        assertEquals(CompletionReason.PARTIAL_SUCCESS, report.completionReason());
        assertEquals(2, report.latestValidations().size());
        assertTrue(report.latestValidations().stream().anyMatch(validation ->
                "goal=test".equals(validation.invocationSummary())
                        && validation.status() == ValidationStatus.FAILED));
        assertTrue(report.latestValidations().stream().anyMatch(validation ->
                "goal=compile".equals(validation.invocationSummary())
                        && validation.status() == ValidationStatus.PASSED));
        assertTrue(report.attentionItems().stream().anyMatch(item -> item.contains("goal=test")));
    }

    @Test
    void shouldTrackDifferentTestClassesAsDifferentValidationTargets() {
        Instant startedAt = Instant.parse("2020-12-20T10:00:00Z");
        TaskExecutionRecorder recorder = new TaskExecutionRecorder(startedAt);
        recordMaven(recorder, "failed-alpha", "goal=test, test=demo.AlphaTest", "BUILD FAILED", 1);
        recordMaven(recorder, "passed-beta", "goal=test, test=demo.BetaTest", "BUILD SUCCESS", 2);

        TaskExecutionReport report = recorder.finish(TaskState.COMPLETED, null);

        assertEquals(CompletionReason.PARTIAL_SUCCESS, report.completionReason());
        assertEquals(2, report.latestValidations().size());
        assertTrue(report.attentionItems().stream().anyMatch(item -> item.contains("demo.AlphaTest")));
        assertTrue(report.attentionItems().stream().noneMatch(item -> item.contains("demo.BetaTest")));
    }

    @Test
    void shouldIgnoreCleanFlagWhenGroupingSameMavenValidationTarget() {
        Instant startedAt = Instant.parse("2020-12-20T10:00:00Z");
        TaskExecutionRecorder recorder = new TaskExecutionRecorder(startedAt);
        recordMaven(recorder, "failed-clean-test", "goal=test, clean", "BUILD FAILED", 1);
        recordMaven(recorder, "passed-test", "goal=test", "BUILD SUCCESS", 2);

        TaskExecutionReport report = recorder.finish(TaskState.COMPLETED, null);

        assertEquals(1, report.latestValidations().size());
        assertEquals(ValidationStatus.PASSED, report.latestValidations().getFirst().status());
        assertEquals(CompletionReason.SUCCESS, report.completionReason());
    }

    @Test
    void shouldNotCreateValidationAttemptWhenMavenApprovalIsRejectedOrTimesOut() {
        Instant startedAt = Instant.parse("2020-12-20T10:00:00Z");
        TaskExecutionRecorder recorder = new TaskExecutionRecorder(startedAt);
        recorder.accept(Phase.WORKSPACE_RESEARCH, event(
                AgentExecutionEvent.Type.TOOL_STARTED,
                "maven-rejected", "maven", "goal=test", startedAt.plusSeconds(1), null, false));
        recorder.accept(Phase.WORKSPACE_RESEARCH, event(
                AgentExecutionEvent.Type.TOOL_COMPLETED,
                "maven-rejected", "maven", "goal=test", startedAt.plusSeconds(2),
                "Maven execution cancelled by user. Approval timed out.", true));

        TaskExecutionReport report = recorder.finish(TaskState.COMPLETED, null);

        assertEquals(0, report.validations().size(), "A declined RUN did not execute Maven");
        assertEquals(CompletionReason.PARTIAL_SUCCESS, report.completionReason());
        assertEquals(ToolOutcome.APPROVAL_REJECTED, report.toolExecutions().getFirst().outcome());
        assertTrue(report.attentionItems().stream().anyMatch(item -> item.contains("approval was declined")));
    }

    @Test
    void shouldKeepCompletedLifecycleStateDistinctFromPartialBusinessOutcomeAfterApprovalTimeout() {
        Instant taskStartedAt = Instant.parse("2020-12-19T10:00:00Z");
        TaskSnapshot seed = new TaskSnapshot(
                UUID.randomUUID(), UUID.randomUUID(), RunMode.AGENT, "Create a new source file",
                TaskState.NEW, null, java.util.List.of(), null, null, null, null,
                TaskExecutionReport.inProgress(taskStartedAt), taskStartedAt, taskStartedAt);
        TaskExecutionRecorder recorder = new TaskExecutionRecorder(taskStartedAt);
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_STARTED,
                "scope-extension", "request_scope_extension", "Request additional approved file scope",
                taskStartedAt.plusSeconds(1), null, false));
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_COMPLETED,
                "scope-extension", "request_scope_extension", "Request additional approved file scope",
                taskStartedAt.plusSeconds(2),
                "Scope extension rejected by user. No additional files were authorized.", true));

        TaskExecutionReport report = recorder.finish(TaskState.COMPLETED, null);
        TaskSnapshot snapshot = seed.withExecutionReport(report).withState(TaskState.COMPLETED);

        assertEquals(TaskState.COMPLETED, snapshot.state(),
                "COMPLETED means the task workflow has ended");
        assertEquals(CompletionReason.PARTIAL_SUCCESS, snapshot.executionReport().completionReason(),
                "The execution report separately records that the requested work was not fully achieved");
        assertEquals(ToolOutcome.APPROVAL_REJECTED, report.toolExecutions().getFirst().outcome());
        assertTrue(report.attentionItems().stream().anyMatch(item -> item.contains("approval was declined")));
    }

    private static void recordMaven(
            TaskExecutionRecorder recorder,
            String callId,
            String summary,
            String buildStatus,
            long offsetSeconds
    ) {
        Instant started = Instant.parse("2020-12-20T10:00:00Z").plusSeconds(offsetSeconds);
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_STARTED, callId, "maven", summary, started, null, false));
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_COMPLETED, callId, "maven", summary, started.plusMillis(500),
                "Maven command finished.\nStatus: " + buildStatus + ".\nExit code: "
                        + ("BUILD SUCCESS".equals(buildStatus) ? "0" : "1") + ".", true));
    }

    private static AgentExecutionEvent event(
            AgentExecutionEvent.Type type,
            String toolCallId,
            String toolName,
            String summary,
            Instant occurredAt,
            String result,
            boolean successful
    ) {
        return new AgentExecutionEvent(null, type, 1, 10, toolCallId, toolName,
                summary, "{goal=test}", result, successful, occurredAt);
    }
}
