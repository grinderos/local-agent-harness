package harness.agent;

import java.util.List;
import java.util.Objects;

/** Structured outcome of one Agent loop, including tool operations that actually ran. */
public record AgentRunResult(
        String response,
        List<String> executedToolNames,
        boolean completed
) {

    public AgentRunResult {
        Objects.requireNonNull(response, "Agent response must not be null");
        Objects.requireNonNull(executedToolNames, "Executed tool names must not be null");
        executedToolNames = List.copyOf(executedToolNames);
        if (executedToolNames.stream().anyMatch(name -> name == null || name.isBlank())) {
            throw new IllegalArgumentException("Executed tool names must not contain blank values");
        }
    }
}
