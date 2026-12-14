package harness.application.task;

import java.util.List;
import java.util.Objects;

/** Read-only workspace findings produced before a task plan is created. */
public record WorkspaceResearchResult(
        String summary,
        List<String> executedToolNames
) {

    public WorkspaceResearchResult {
        if (summary == null || summary.isBlank()) {
            throw new IllegalArgumentException("Research summary must not be empty");
        }
        Objects.requireNonNull(executedToolNames, "Executed tool names must not be null");
        executedToolNames = List.copyOf(executedToolNames);
        if (executedToolNames.isEmpty()) {
            throw new IllegalArgumentException("Research must execute at least one read-only workspace tool");
        }
    }
}
