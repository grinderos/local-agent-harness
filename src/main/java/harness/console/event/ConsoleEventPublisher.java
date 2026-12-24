package harness.console.event;

import harness.agent.event.AgentExecutionEvent;
import harness.agent.event.AgentExecutionListener;
import harness.application.event.ApplicationEvent;
import harness.application.event.ApplicationEventPublisher;
import harness.application.event.TaskStateChangedEvent;

import java.io.PrintStream;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Objects;

/** Console adapter for concise task progress and detailed Agent execution events. */
public final class ConsoleEventPublisher implements ApplicationEventPublisher, AgentExecutionListener {

    private static final int MAX_RESULT_PREVIEW = 140;

    private final PrintStream output;
    private final boolean showDetails;

    public ConsoleEventPublisher(PrintStream output) {
        this(output, Boolean.getBoolean("harness.agent.trace.details"));
    }

    public ConsoleEventPublisher(PrintStream output, boolean showDetails) {
        this.output = Objects.requireNonNull(output, "Output stream must not be null");
        this.showDetails = showDetails;
    }

    @Override
    public void publish(ApplicationEvent event) {
        Objects.requireNonNull(event, "Application event must not be null");
        if (event instanceof TaskStateChangedEvent taskEvent) {
            String shortTaskId = taskEvent.taskId().toString().substring(0, 8);
            output.printf("[" + LocalDateTime.now() +"] " + "[task %s] %s — %s%n",
                    shortTaskId, taskEvent.newState(), taskEvent.message());
            output.flush();
        }
    }

    /** Full arguments/results remain in the event for a future expandable UI details panel. */
    @Override
    public void onEvent(AgentExecutionEvent event) {
        Objects.requireNonNull(event, "Agent execution event must not be null");
        if (event.type() == AgentExecutionEvent.Type.TOOL_COMPLETED) {
            output.printf("[" + LocalDateTime.now() + "] " + "[agent %d/%d] %s — %s — %s%n",
                    event.iteration(), event.maxIterations(), event.toolName(),
                    event.summary(), summarizeOutcome(event));
            if (showDetails) {
                output.println("  arguments: " + (event.arguments() == null ? "(none)" : event.arguments()));
                output.println("  result: " + (event.result() == null ? "(none)" : event.result()));
            }
            output.flush();
        } else if (event.type() == AgentExecutionEvent.Type.ITERATION_LIMIT_REACHED) {
            output.printf("[agent] Stopped: maximum iteration limit reached (%d/%d). Task is incomplete.%n",
                    event.iteration(), event.maxIterations());
            output.flush();
        }
    }

    private String summarizeOutcome(AgentExecutionEvent event) {
        String result = event.result() == null ? "" : event.result();
        if (!event.successful()) {
            return "ERROR: " + preview(firstLine(result));
        }
        if (isApprovalRejected(event.toolName(), result)) {
            return "APPROVAL REJECTED";
        }
        if ("maven".equals(event.toolName())) {
            String status = result.lines()
                    .filter(line -> line.startsWith("Status:"))
                    .findFirst()
                    .orElse("Maven finished; detailed output hidden");
            return preview(status);
        }
        // Do not infer cancellation from arbitrary tool output: a filename or source snippet
        // may legitimately contain the word "canceled". Task cancellation is represented
        // by the task state and the structured execution report.
        return "OK";
    }

    private boolean isApprovalRejected(String toolName, String result) {
        String normalized = result.toLowerCase(Locale.ROOT).stripLeading();
        return ("delete_file".equals(toolName)
                && normalized.startsWith("deletion cancelled by user:"))
                || ("maven".equals(toolName)
                && normalized.startsWith("maven execution cancelled by user."));
    }

    private String firstLine(String value) {
        return value.lines().findFirst().orElse("Tool execution failed");
    }

    private String preview(String value) {
        String compact = value.replace('\n', ' ').replace('\r', ' ').trim();
        if (compact.length() <= MAX_RESULT_PREVIEW) {
            return compact;
        }
        return compact.substring(0, MAX_RESULT_PREVIEW - 1) + "…";
    }
}
