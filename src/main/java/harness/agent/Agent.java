package harness.agent;

import harness.agent.planning.AgentPlan;
import harness.api.ChatClient;
import harness.config.RunMode;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.FunctionCall;
import harness.model.ToolCall;
import harness.model.ToolDefinition;
import harness.tools.ToolPolicy;
import harness.tools.ToolRegistry;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Controls the LLM tool-calling loop. */
public class Agent {

    private final ChatClient client;
    private final ToolRegistry toolRegistry;
    private final String model;
    private final int maxIterations;
    private final ToolPolicy toolPolicy;

    /** Creates an agent with the full AGENT tool policy for backwards compatibility. */
    public Agent(ChatClient client, ToolRegistry toolRegistry, String model, int maxIterations) {
        this(client, toolRegistry, model, maxIterations, ToolPolicy.forMode(RunMode.AGENT));
    }

    public Agent(ChatClient client, ToolRegistry toolRegistry, String model, int maxIterations, ToolPolicy toolPolicy) {
        this.client = Objects.requireNonNull(client, "Chat client must not be null");
        this.toolRegistry = Objects.requireNonNull(toolRegistry, "Tool registry must not be null");
        this.model = Objects.requireNonNull(model, "Model must not be null");
        this.toolPolicy = Objects.requireNonNull(toolPolicy, "Tool policy must not be null");

        if (maxIterations <= 0) {
            throw new IllegalArgumentException("maxIterations must be greater than zero");
        }
        this.maxIterations = maxIterations;
    }

    /** Runs the agent for a user task. */
    public String run(String userMessage) throws IOException {
        return runWithResult(userMessage, null).response();
    }

    /** Runs the agent with an optional pre-generated plan. */
    public String run(String userMessage, AgentPlan plan) throws IOException {
        return runWithResult(userMessage, plan).response();
    }

    /** Runs the agent and returns successful tool dispatches for workflow-level verification. */
    public AgentRunResult runWithResult(String userMessage) throws IOException {
        return runWithResult(userMessage, null);
    }

    /** Runs the agent with an optional plan and returns successful tool dispatches. */
    public AgentRunResult runWithResult(String userMessage, AgentPlan plan) throws IOException {
        if (userMessage == null || userMessage.isBlank()) {
            throw new IllegalArgumentException("User message must not be empty");
        }

        List<ToolDefinition> toolDefinitions = toolRegistry.getDefinitions(toolPolicy);
        System.out.printf("Call Agent: model=%s; tools:%s; mode=%s; max iterations=%s%n",
                model, toolDefinitions, toolPolicy.mode(), maxIterations);

        String initialMessage = userMessage;
        if (plan != null) {
            initialMessage += """
                    Execution plan generated before execution:
                    %s

                    Follow the plan in the specified order.
                    If you discover that a step needs adjustment,
                    use your judgment while keeping the original task as the goal.
                    """.formatted(plan.toPromptText());
        }

        System.out.println("\nRequest to agent:\n'''\n" + initialMessage + "\n'''");
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(ChatMessage.user(initialMessage));
        List<String> executedToolNames = new ArrayList<>();

        for (int iteration = 1; iteration <= maxIterations; iteration++) {
            System.out.printf("Agent iteration: %d/%d%n", iteration, maxIterations);

            ChatRequest request = new ChatRequest(model, messages, false, toolDefinitions);
            ChatMessage assistantMessage = client.chat(request).message();
            if (assistantMessage == null) {
                throw new IOException("Agent received an empty assistant message");
            }
            messages.add(assistantMessage);

            List<ToolCall> toolCalls = assistantMessage.toolCalls();
            if (toolCalls == null || toolCalls.isEmpty()) {
                return new AgentRunResult(
                        assistantMessage.content() == null ? "" : assistantMessage.content(),
                        executedToolNames,
                        true
                );
            }

            if (iteration == maxIterations) {
                return new AgentRunResult(
                        "Agent stopped: maximum number of iterations reached before executing the requested tools.",
                        executedToolNames,
                        false
                );
            }

            for (ToolCall toolCall : toolCalls) {
                ToolExecution execution = executeToolCall(toolCall);
                if (execution.dispatchedSuccessfully()) {
                    executedToolNames.add(toolCall.function().name());
                }
                messages.add(ChatMessage.tool(toolCall.function().name(), toolCall.id(), execution.result()));
            }
            System.out.println();
        }

        throw new IllegalStateException("Agent finished unexpectedly");
    }

    private ToolExecution executeToolCall(ToolCall toolCall) {
        if (toolCall == null || toolCall.function() == null) {
            throw new IllegalArgumentException("Invalid tool call received from LLM");
        }

        FunctionCall function = toolCall.function();
        if (function.name() == null || function.name().isBlank()) {
            throw new IllegalArgumentException("Tool name must not be empty");
        }

        try {
            System.out.printf("Executing tool: id=%s, name=%s, arguments=%s%n",
                    toolCall.id(), function.name(), function.arguments());

            return new ToolExecution(toolRegistry.execute(toolCall, toolPolicy), true);
        } catch (RuntimeException exception) {
            String errorMessage = exception.getMessage() != null
                    ? exception.getMessage()
                    : exception.getClass().getSimpleName();
            return new ToolExecution("Tool execution failed: " + errorMessage, false);
        }
    }

    private record ToolExecution(String result, boolean dispatchedSuccessfully) {
    }
}
