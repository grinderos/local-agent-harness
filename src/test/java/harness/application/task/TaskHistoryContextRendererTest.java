package harness.application.task;

import harness.agent.event.AgentExecutionEvent;
import harness.agent.planning.AgentPlan;
import harness.config.RunMode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static harness.application.task.TaskExecutionReport.Phase;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskHistoryContextRendererTest {

    @Test
    void shouldMarkPriorValidationAndFileEvidenceAsHistoricalAndDistinguishSupersededAttempts() {
        Instant startedAt = Instant.parse("2020-12-19T10:00:00Z");
        TaskSnapshot seed = new TaskSnapshot(
                UUID.randomUUID(), UUID.randomUUID(), RunMode.AGENT, "Fix the previous implementation",
                TaskState.NEW, null, List.of(), null, null, null, null,
                TaskExecutionReport.inProgress(startedAt), startedAt, startedAt);
        TaskExecutionRecorder recorder = new TaskExecutionRecorder(startedAt);
        recordMaven(recorder, "failed", "BUILD FAILED", startedAt.plusSeconds(1));
        recordMaven(recorder, "passed", "BUILD SUCCESS", startedAt.plusSeconds(2));
        TaskExecutionReport report = recorder.finish(TaskState.COMPLETED, null);

        TaskSnapshot previousTask = seed
                .withResearch(new WorkspaceResearchResult(
                        "Historical source observation: Summarizer.add returned left - right.",
                        List.of("read_file", "maven")))
                .withPlan(new AgentPlan(
                        List.of(new AgentPlan.Step(1, "Change the old Summarizer implementation")),
                        List.of("src/main/java/demo/Summarizer.java")))
                .withExecutionReport(report)
                .withState(TaskState.COMPLETED);

        String rendered = TaskHistoryContextRenderer.render(List.of(previousTask)).content();
        rendered = rendered.replaceAll("\\s+", " ");

        assertTrue(rendered.contains("HISTORICAL TASK ARCHIVE"));
        assertTrue(rendered.contains("None of these entries establishes the current state of the workspace"));
        assertTrue(rendered.contains("Research summary captured during that historical task"));
        assertTrue(rendered.contains("Historical source observation: Summarizer.add returned left - right."));
        assertTrue(rendered.contains("Research tools recorded for that task: read_file, maven"));
        assertTrue(rendered.contains("Historical plan (not a current instruction)"));
        assertTrue(rendered.contains("[SUPERSEDED] maven goal=test => FAILED"));
        assertTrue(rendered.contains("[LATEST_AT_TASK_COMPLETION] maven goal=test => PASSED"));
        assertTrue(rendered.contains("not a statement about the current workspace"));
        assertFalse(rendered.contains("Current Maven status: BUILD FAILED"));
    }

    private static void recordMaven(
            TaskExecutionRecorder recorder,
            String callId,
            String status,
            Instant startedAt
    ) {
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_STARTED, callId, startedAt, null, false));
        recorder.accept(Phase.AGENT_EXECUTION, event(
                AgentExecutionEvent.Type.TOOL_COMPLETED, callId, startedAt.plusMillis(100),
                "Maven command finished.\nStatus: " + status + ".\nExit code: "
                        + ("BUILD SUCCESS".equals(status) ? "0" : "1") + ".", true));
    }

    private static AgentExecutionEvent event(
            AgentExecutionEvent.Type type,
            String callId,
            Instant occurredAt,
            String result,
            boolean successful
    ) {
        return new AgentExecutionEvent(null, type, 1, 10, callId, "maven",
                "goal=test", "{goal=test}", result, successful, occurredAt);
    }
}
