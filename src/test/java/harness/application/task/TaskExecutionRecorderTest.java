package harness.application.task;

import harness.agent.event.AgentExecutionEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static harness.application.task.TaskExecutionReport.ChangeType;
import static harness.application.task.TaskExecutionReport.CompletionReason;
import static harness.application.task.TaskExecutionReport.Phase;
import static harness.application.task.TaskExecutionReport.ToolOutcome;
import static harness.application.task.TaskExecutionReport.ValidationStatus;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskExecutionRecorderTest {

    @Test
    void shouldRecordSuccessfulFileChangeWithoutKeepingArgumentsOrFileContent() {
        Instant startedAt = Instant.now();
        TaskExecutionRecorder recorder = new TaskExecutionRecorder(startedAt);
        String secretSource = "password=super-secret-value";
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_STARTED,
                "write-1", "write_file", "src/main/resources/application.yml (content: 28 chars)",
                "{path=src/main/resources/application.yml, content=" + secretSource + "}", null, false,
                startedAt.plusMillis(1)));
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_COMPLETED,
                "write-1", "write_file", "src/main/resources/application.yml (content: 28 chars)",
                "{path=src/main/resources/application.yml, content=" + secretSource + "}",
                "File overwritten successfully: src/main/resources/application.yml", true,
                startedAt.plusMillis(20)));

        TaskExecutionReport report = recorder.finish(TaskState.COMPLETED, null);

        assertEquals(CompletionReason.SUCCESS, report.completionReason());
        assertEquals(1, report.toolExecutions().size());
        assertEquals(Phase.AGENT_EXECUTION, report.toolExecutions().getFirst().phase());
        assertEquals(ToolOutcome.SUCCEEDED, report.toolExecutions().getFirst().outcome());
        assertEquals(1, report.fileChanges().size());
        assertEquals(ChangeType.UPDATED, report.fileChanges().getFirst().type());
        assertEquals("src/main/resources/application.yml", report.fileChanges().getFirst().path());
        assertFalse(report.toString().contains(secretSource));
        assertFalse(report.toString().contains("content="));
    }

    @Test
    void shouldRecordMavenBuildStatusExitCodeAndTruncationMarker() {
        Instant startedAt = Instant.now();
        TaskExecutionRecorder recorder = new TaskExecutionRecorder(startedAt);
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_STARTED,
                "maven-1", "maven", "goal=test", "{goal=test}", null, false,
                startedAt.plusMillis(1)));
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_COMPLETED,
                "maven-1", "maven", "goal=test", "{goal=test}",
                "Maven command finished.\nStatus: BUILD SUCCESS.\nExit code: 0.\n[Output truncated: maximum 30000 characters]",
                true, startedAt.plusSeconds(2)));

        TaskExecutionReport report = recorder.finish(TaskState.COMPLETED, null);

        assertEquals(1, report.validations().size());
        assertEquals(ValidationStatus.PASSED, report.validations().getFirst().status());
        assertEquals(0, report.validations().getFirst().exitCode());
        assertTrue(report.validations().getFirst().outputTruncated());
        assertFalse(report.validations().getFirst().diagnostic().contains("Process output"));
    }

    @Test
    void shouldNotTreatCancellationWordsInsideReadFileContentAsTaskCancellation() {
        Instant startedAt = Instant.now();
        TaskExecutionRecorder recorder = new TaskExecutionRecorder(startedAt);
        recorder.accept(Phase.WORKSPACE_RESEARCH, event(
                AgentExecutionEvent.Type.TOOL_STARTED,
                "read-content", "read_file", "src/main/java/Example.java", "{path=Example.java}", null, false,
                startedAt.plusMillis(1)));
        recorder.accept(Phase.WORKSPACE_RESEARCH, event(
                AgentExecutionEvent.Type.TOOL_COMPLETED,
                "read-content", "read_file", "src/main/java/Example.java", "{path=Example.java}",
                "The file contains the phrase: Deletion cancelled by user: this is only example text.",
                true, startedAt.plusMillis(10)));

        TaskExecutionReport report = recorder.finish(TaskState.COMPLETED, null);

        assertEquals(CompletionReason.SUCCESS, report.completionReason());
        assertEquals(ToolOutcome.SUCCEEDED, report.toolExecutions().getFirst().outcome());
        assertFalse(report.toString().contains("Deletion cancelled by user"));
    }

    @Test
    void shouldClassifyCompletedTaskWithToolFailureAsPartialSuccess() {
        Instant startedAt = Instant.now();
        TaskExecutionRecorder recorder = new TaskExecutionRecorder(startedAt);
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_STARTED,
                "read-1", "read_file", "src/main/java/Missing.java", "{path=Missing.java}", null, false,
                startedAt.plusMillis(1)));
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_COMPLETED,
                "read-1", "read_file", "src/main/java/Missing.java", "{path=Missing.java}",
                "Tool execution failed: password=hidden-value", false, startedAt.plusMillis(50)));

        TaskExecutionReport report = recorder.finish(TaskState.COMPLETED, null);

        assertEquals(CompletionReason.PARTIAL_SUCCESS, report.completionReason());
        assertEquals(ToolOutcome.FAILED, report.toolExecutions().getFirst().outcome());
        assertTrue(report.toolExecutions().getFirst().outcomeSummary().contains("<redacted>"));
        assertFalse(report.toolExecutions().getFirst().outcomeSummary().contains("hidden-value"));
        assertEquals(1, report.attentionItems().size());
    }

    @Test
    void shouldTreatFailedMavenBuildAsPartialFailureRatherThanSuccessfulToolExecution() {
        Instant startedAt = Instant.now();
        TaskExecutionRecorder recorder = new TaskExecutionRecorder(startedAt);
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_STARTED,
                "maven-failed", "maven", "goal=test", "{goal=test}", null, false,
                startedAt.plusMillis(1)));
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_COMPLETED,
                "maven-failed", "maven", "goal=test", "{goal=test}",
                "Maven command finished.\nStatus: BUILD FAILED.\nExit code: 1.\nProcess output: password=must-not-be-retained",
                true, startedAt.plusSeconds(2)));

        TaskExecutionReport report = recorder.finish(TaskState.COMPLETED, null);

        assertEquals(CompletionReason.PARTIAL_SUCCESS, report.completionReason());
        assertEquals(ToolOutcome.FAILED, report.toolExecutions().getFirst().outcome());
        assertEquals(ValidationStatus.FAILED, report.validations().getFirst().status());
        assertEquals(1, report.validations().getFirst().exitCode());
        assertTrue(report.attentionItems().getFirst().contains("BUILD FAILED"));
        assertFalse(report.toString().contains("Process output"));
        assertFalse(report.toString().contains("must-not-be-retained"));
    }

    @Test
    void shouldClassifyDeclinedApprovalAsRejectedRatherThanSuccessfulFileChange() {
        Instant startedAt = Instant.now();
        TaskExecutionRecorder recorder = new TaskExecutionRecorder(startedAt);
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_STARTED,
                "delete-1", "delete_file", "src/main/resources/obsolete.yml", "{path=obsolete.yml}", null, false,
                startedAt.plusMillis(1)));
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_COMPLETED,
                "delete-1", "delete_file", "src/main/resources/obsolete.yml", "{path=obsolete.yml}",
                "Deletion cancelled by user: src/main/resources/obsolete.yml", true,
                startedAt.plusMillis(30)));

        TaskExecutionReport report = recorder.finish(TaskState.COMPLETED, null);

        assertEquals(CompletionReason.PARTIAL_SUCCESS, report.completionReason());
        assertEquals(ToolOutcome.APPROVAL_REJECTED, report.toolExecutions().getFirst().outcome());
        assertTrue(report.fileChanges().isEmpty());
        assertTrue(report.attentionItems().getFirst().contains("approval was declined"));
    }

    @Test
    void shouldRedactCredentialLikeToolNamesIdsAndFilePaths() {
        Instant startedAt = Instant.now();
        TaskExecutionRecorder recorder = new TaskExecutionRecorder(startedAt);
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_STARTED,
                "call-Bearer secret-id",
                "token=tool-secret",
                "token=tool-secret",
                "{}", null, false, startedAt.plusMillis(1)));
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_COMPLETED,
                "call-Bearer secret-id",
                "token=tool-secret",
                "token=tool-secret",
                "{}", "Tool execution failed: operation unavailable", false, startedAt.plusMillis(10)));
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_STARTED,
                "write-credential-path", "create_file", "api_key=path-secret.txt", "{}", null, false,
                startedAt.plusMillis(11)));
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_COMPLETED,
                "write-credential-path", "create_file", "api_key=path-secret.txt", "{}",
                "File created successfully: api_key=path-secret.txt", true, startedAt.plusMillis(20)));

        TaskExecutionReport report = recorder.finish(TaskState.COMPLETED, null);
        String rendered = report.toString();

        assertFalse(rendered.contains("tool-secret"));
        assertFalse(rendered.contains("secret-id"));
        assertFalse(rendered.contains("path-secret"));
        assertTrue(rendered.contains("<redacted>"));
    }

    @Test
    void shouldMarkToolStartedButNotCompletedAsCancelledAndKeepNoCompletionTime() {
        Instant startedAt = Instant.now();
        TaskExecutionRecorder recorder = new TaskExecutionRecorder(startedAt);
        recorder.accept(Phase.WORKSPACE_RESEARCH, event(
                AgentExecutionEvent.Type.TOOL_STARTED,
                "read-1", "search_in_files", "query=password=top-secret in application.yml", "{query=top-secret}", null, false,
                startedAt.plusMillis(1)));

        TaskExecutionReport report = recorder.finish(TaskState.CANCELLED, "User requested cancellation");

        assertEquals(CompletionReason.CANCELLED, report.completionReason());
        assertEquals(ToolOutcome.CANCELLED, report.toolExecutions().getFirst().outcome());
        assertEquals("Search file contents in workspace", report.toolExecutions().getFirst().summary());
        assertNull(report.toolExecutions().getFirst().completedAt());
        assertFalse(report.toString().contains("top-secret"));
        assertTrue(report.attentionItems().getFirst().contains("cancelled before completion"));
    }

    @Test
    void shouldMarkIterationLimitAsDistinctCompletionReason() {
        Instant startedAt = Instant.now();
        TaskExecutionRecorder recorder = new TaskExecutionRecorder(startedAt);
        recorder.accept(Phase.AGENT_EXECUTION, new AgentExecutionEvent(
                null,
                AgentExecutionEvent.Type.ITERATION_LIMIT_REACHED,
                10,
                10,
                null,
                null,
                "Maximum number of iterations reached",
                null,
                null,
                false,
                startedAt.plusSeconds(1)
        ));

        TaskExecutionReport report = recorder.finish(TaskState.FAILED, "Agent execution did not complete");

        assertEquals(CompletionReason.ITERATION_LIMIT, report.completionReason());
        assertTrue(report.attentionItems().stream().anyMatch(item -> item.contains("maximum iteration limit")));
    }

    private static AgentExecutionEvent event(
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
                null, type, 1, 10, toolCallId, toolName, summary, arguments, result, successful, occurredAt);
    }
}
