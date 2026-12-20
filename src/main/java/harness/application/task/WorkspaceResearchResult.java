package harness.application.task;

import harness.agent.context.AgentConversationContext;

import java.util.List;
import java.util.Objects;

/** Relevant workspace findings, evidence and shared Agent context produced before planning. */
public record WorkspaceResearchResult(
        String summary,
        List<String> executedToolNames,
        AgentConversationContext conversationContext
) {

    /** Source-compatible constructor for callers that do not provide a prior Agent context. */
    public WorkspaceResearchResult(String summary, List<String> executedToolNames) {
        this(summary, executedToolNames, new AgentConversationContext());
    }

    public WorkspaceResearchResult {
        if (summary == null || summary.isBlank()) {
            throw new IllegalArgumentException("Research summary must not be empty");
        }
        Objects.requireNonNull(executedToolNames, "Executed tool names must not be null");
        executedToolNames = List.copyOf(executedToolNames);
        if (executedToolNames.isEmpty()) {
            throw new IllegalArgumentException("Research must execute at least one relevant workspace evidence tool");
        }
        Objects.requireNonNull(conversationContext, "Research conversation context must not be null");
    }
}
