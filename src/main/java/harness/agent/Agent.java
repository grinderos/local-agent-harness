package harness.agent;

import harness.agent.budget.TaskBudget;
import harness.agent.context.AgentConversationContext;
import harness.agent.context.ContextManager;
import harness.agent.context.ConversationCompactor;
import harness.agent.context.ToolResultDeduplicator;
import harness.agent.event.AgentExecutionEvent;
import harness.agent.event.AgentExecutionListener;
import harness.agent.planning.AgentPlan;
import harness.api.ChatClient;
import harness.cancellation.TaskCancelledException;
import harness.config.RunMode;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.model.FunctionCall;
import harness.model.ToolCall;
import harness.model.ToolDefinition;
import harness.tools.ToolExecutionRejectedException;
import harness.tools.ToolPolicy;
import harness.tools.ToolRegistry;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/** Controls the LLM tool-calling loop. Diagnostic details are published as structured events. */
public class Agent {

    private static final int MAX_SUMMARY_VALUE_LENGTH = 100;

    private final ChatClient client;
    private final ToolRegistry toolRegistry;
    private final String model;
    private final int maxIterations;
    private final ToolPolicy toolPolicy;
    private final UUID sessionId;
    private final AgentExecutionListener executionListener;
    private final ContextManager contextManager;
    private final ConversationCompactor conversationCompactor;
    private final TaskBudget taskBudget;
    private final ChatClient compactionClient;

    public Agent(ChatClient client, ToolRegistry toolRegistry, String model, int maxIterations) {
        this(client, toolRegistry, model, maxIterations, ToolPolicy.forMode(RunMode.AGENT));
    }

    public Agent(ChatClient client, ToolRegistry toolRegistry, String model, int maxIterations, ToolPolicy toolPolicy) {
        this(client, toolRegistry, model, maxIterations, toolPolicy, null, AgentExecutionListener.noOp());
    }

    public Agent(
            ChatClient client,
            ToolRegistry toolRegistry,
            String model,
            int maxIterations,
            ToolPolicy toolPolicy,
            UUID sessionId,
            AgentExecutionListener executionListener
    ) {
        this(client, toolRegistry, model, maxIterations, toolPolicy, sessionId,
                executionListener, ContextManager.defaults());
    }

    public Agent(
            ChatClient client,
            ToolRegistry toolRegistry,
            String model,
            int maxIterations,
            ToolPolicy toolPolicy,
            UUID sessionId,
            AgentExecutionListener executionListener,
            ContextManager contextManager
    ) {
        this(client, toolRegistry, model, maxIterations, toolPolicy, sessionId,
                executionListener, contextManager, TaskBudget.unlimited());
    }

    public Agent(
            ChatClient client,
            ToolRegistry toolRegistry,
            String model,
            int maxIterations,
            ToolPolicy toolPolicy,
            UUID sessionId,
            AgentExecutionListener executionListener,
            ContextManager contextManager,
            TaskBudget taskBudget
    ) {
        this.client = Objects.requireNonNull(client, "Chat client must not be null");
        this.toolRegistry = Objects.requireNonNull(toolRegistry, "Tool registry must not be null");
        this.model = Objects.requireNonNull(model, "Model must not be null");
        this.toolPolicy = Objects.requireNonNull(toolPolicy, "Tool policy must not be null");
        this.sessionId = sessionId;
        this.executionListener = Objects.requireNonNull(executionListener, "Agent execution listener must not be null");
        this.contextManager = Objects.requireNonNull(contextManager, "Context manager must not be null");
        this.taskBudget = Objects.requireNonNull(taskBudget, "Task budget must not be null");
        this.compactionClient = new ChatClient() {
            @Override
            public String model() {
                return Agent.this.client.model();
            }

            @Override
            public ChatResponse chat(ChatRequest request) throws IOException {
                return Agent.this.client.chat(request, Agent.this.taskBudget.cancellationToken());
            }
        };
        this.conversationCompactor = new ConversationCompactor(this.contextManager);
        if (maxIterations <= 0) {
            throw new IllegalArgumentException("maxIterations must be greater than zero");
        }
        this.maxIterations = maxIterations;
    }

    public String run(String userMessage) throws IOException {
        return runWithResult(userMessage, null).response();
    }

    public String run(String userMessage, AgentPlan plan) throws IOException {
        return runWithResult(userMessage, plan).response();
    }

    public AgentRunResult runWithResult(String userMessage) throws IOException {
        return runWithResult(userMessage, null);
    }

    public AgentRunResult runWithResult(String userMessage, AgentPlan plan) throws IOException {
        return runWithResult(userMessage, plan, new AgentConversationContext());
    }

    /**
     * Continues a task-scoped conversation using the supplied context. The same context may be
     * passed from Research to Execution so prior tool results and deduplication references to remain
     * available without creating an unrelated Agent history.
     */
    public AgentRunResult runWithResult(
            String userMessage,
            AgentPlan plan,
            AgentConversationContext conversationContext
    ) throws IOException {
        if (userMessage == null || userMessage.isBlank()) {
            throw new IllegalArgumentException("User message must not be empty");
        }
        Objects.requireNonNull(conversationContext, "Agent conversation context must not be null");

        // The global task call/time budget stays shared, but repeated-identical-call protection
        // starts fresh for each independent model-driven phase (Research or Execution).
        taskBudget.beginAgentPhase();

        List<ToolDefinition> toolDefinitions = toolRegistry.getDefinitions(toolPolicy);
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

        List<ChatMessage> messages = new ArrayList<>(conversationContext.messages());
        messages.add(ChatMessage.user(initialMessage));
        conversationContext.replaceMessages(messages);
        List<String> executedToolNames = new ArrayList<>();
        ToolResultDeduplicator deduplicator = conversationContext.toolResultDeduplicator();

        for (int iteration = 1; iteration <= maxIterations; iteration++) {
            taskBudget.checkTimeLimit("Agent model request");
            messages = new ArrayList<>(compactAgentHistory(messages, toolDefinitions, deduplicator));
            conversationContext.replaceMessages(messages);
            taskBudget.checkTimeLimit("Agent model request preparation");

            ChatRequest request = new ChatRequest(model, messages, false, toolDefinitions);
            contextManager.validateRequest(request, "Agent");
            ChatResponse response = client.chat(request, taskBudget.cancellationToken());
            taskBudget.checkTimeLimit("Agent model response");

            if (response == null || response.message() == null) {
                throw new IOException("Agent received an empty assistant response");
            }
            ChatMessage assistantMessage = response.message();
            if (!"assistant".equals(assistantMessage.role())) {
                throw new IOException("Agent received a response with an unexpected message role");
            }
            messages.add(assistantMessage);
            conversationContext.replaceMessages(messages);

            List<ToolCall> toolCalls = assistantMessage.toolCalls();
            if (toolCalls == null || toolCalls.isEmpty()) {
                return new AgentRunResult(
                        assistantMessage.content() == null ? "" : assistantMessage.content(),
                        executedToolNames,
                        true
                );
            }

            if (iteration == maxIterations) {
                publish(new AgentExecutionEvent(
                        sessionId, AgentExecutionEvent.Type.ITERATION_LIMIT_REACHED,
                        iteration, maxIterations, null, null,
                        "Maximum number of iterations reached", null, null, false, Instant.now()
                ));
                return new AgentRunResult(
                        "Agent stopped: maximum number of iterations reached before executing the requested tools.",
                        executedToolNames,
                        false
                );
            }

            taskBudget.checkTimeLimit("Agent tool dispatch preparation");
            messages = new ArrayList<>(compactAgentHistory(messages, toolDefinitions, deduplicator));
            conversationContext.replaceMessages(messages);
            contextManager.validateRequest(
                    new ChatRequest(model, messages, false, toolDefinitions), "Agent tool dispatch");
            taskBudget.reserveToolCalls(toolCalls, "Agent tool dispatch");

            for (ToolCall toolCall : toolCalls) {
                taskBudget.checkTimeLimit("Agent tool dispatch");
                ToolExecution execution = executeToolCall(toolCall, iteration, messages, deduplicator);
                if (execution.operationExecuted()) {
                    executedToolNames.add(toolCall.function().name());
                }
                messages.add(ChatMessage.tool(toolCall.function().name(), toolCall.id(), execution.result()));
                conversationContext.replaceMessages(messages);
            }
        }
        throw new IllegalStateException("Agent finished unexpectedly");
    }

    /**
     * Compacts history while ensuring every retained result reference still points to a full result
     * in the shared task context. If compaction removes a referenced source, the short reference is
     * expanded and compaction is retried.
     */
    private List<ChatMessage> compactAgentHistory(
            List<ChatMessage> messages,
            List<ToolDefinition> toolDefinitions,
            ToolResultDeduplicator deduplicator
    ) throws IOException {
        List<ChatMessage> candidate = messages;
        for (int attempt = 0; attempt <= messages.size(); attempt++) {
            List<ChatMessage> compacted = conversationCompactor.compactAgentHistory(
                    candidate, compactionClient, model, toolDefinitions);
            List<ChatMessage> restored = deduplicator.restoreDanglingReferences(compacted);
            if (restored.equals(compacted)) {
                return compacted;
            }
            candidate = restored;
        }
        throw new IOException("Could not preserve tool-result references while compacting Agent history");
    }

    private ToolExecution executeToolCall(
            ToolCall toolCall,
            int iteration,
            List<ChatMessage> messages,
            ToolResultDeduplicator deduplicator
    ) {
        if (toolCall == null || toolCall.function() == null) {
            throw new IllegalArgumentException("Invalid tool call received from LLM");
        }

        FunctionCall function = toolCall.function();
        if (function.name() == null || function.name().isBlank()) {
            throw new IllegalArgumentException("Tool name must not be empty");
        }

        String summary = summarizeToolArguments(function.name(), function.arguments());
        String arguments = contextManager.limitDiagnosticText(String.valueOf(function.arguments()));
        publish(new AgentExecutionEvent(
                sessionId, AgentExecutionEvent.Type.TOOL_STARTED, iteration, maxIterations,
                toolCall.id(), function.name(), summary, arguments, null, false, Instant.now()
        ));

        try {
            String rawResult = toolRegistry.execute(toolCall, toolPolicy, taskBudget.cancellationToken());
            String deduplicatedResult = deduplicator.deduplicate(
                    toolCall,
                    rawResult,
                    messages,
                    toolRegistry.supportsResultDeduplication(function.name())
            );
            String safeResult = ToolResultDeduplicator.referencedToolCallId(deduplicatedResult) != null
                    && deduplicatedResult.length() > contextManager.maxToolResultChars()
                    ? rawResult : deduplicatedResult;
            String result = contextManager.limitToolResult(safeResult);
            publish(new AgentExecutionEvent(
                    sessionId, AgentExecutionEvent.Type.TOOL_COMPLETED, iteration, maxIterations, toolCall.id(),
                    function.name(), summary, arguments, result, true, Instant.now())
            );
            return new ToolExecution(result, true);
        } catch (TaskCancelledException exception) {
            throw exception;
        } catch (ToolExecutionRejectedException exception) {
            String result = contextManager.limitToolResult(exception.getMessage());
            // Approval rejection is a handled tool outcome, not an execution failure. Keep the
            // structured event successful so TaskExecutionRecorder and the console can classify
            // it as APPROVAL_REJECTED, but do not count the underlying operation as executed.
            publish(new AgentExecutionEvent(
                    sessionId, AgentExecutionEvent.Type.TOOL_COMPLETED, iteration, maxIterations, toolCall.id(),
                    function.name(), summary, arguments, result, true, Instant.now()
            ));
            return new ToolExecution(result, false);
        } catch (RuntimeException exception) {
            String errorMessage = exception.getMessage() != null
                    ? exception.getMessage() : exception.getClass().getSimpleName();
            String result = contextManager.limitToolResult("Tool execution failed: " + errorMessage);
            publish(new AgentExecutionEvent(
                    sessionId, AgentExecutionEvent.Type.TOOL_COMPLETED, iteration, maxIterations,
                    toolCall.id(), function.name(), summary, arguments, result, false, Instant.now()
            ));
            return new ToolExecution(result, false);
        }
    }

    private void publish(AgentExecutionEvent event) {
        try {
            executionListener.onEvent(event);
        } catch (RuntimeException exception) {
            System.getLogger(Agent.class.getName()).log(
                    System.Logger.Level.WARNING,
                    "Agent execution listener failed; the task will continue",
                    exception
            );
        }
    }

    private static String summarizeToolArguments(String toolName, Map<String, Object> arguments) {
        Map<String, Object> args = arguments == null ? Map.of() : arguments;
        String path = shortValue(args.get("path"));
        return switch (toolName) {
            case "list_directory" -> path.isBlank() ? "." : path;
            case "read_file", "delete_file" -> path;
            case "search_files" -> "name=" + shortValue(args.get("name")) + " in " + (path.isBlank() ? "." : path);
            case "search_in_files" -> "query=" + shortValue(args.get("query")) + " in " + (path.isBlank() ? "." : path);
            case "create_file", "write_file" -> path + " (content: " + length(args.get("content")) + " chars)";
            case "apply_patch" -> path + " (replace: " + length(args.get("old_text"))
                    + " chars; with: " + length(args.get("new_text")) + " chars)";
            case "maven" -> mavenSummary(args);
            case "git_status", "git_diff" -> "workspace";
            default -> args.isEmpty() ? "no arguments" : "arguments: " + args.keySet().stream()
                    .sorted().collect(Collectors.joining(", "));
        };
    }

    private static String mavenSummary(Map<String, Object> args) {
        String goal = shortValue(args.get("goal"));
        String testClass = shortValue(args.get("test_class"));
        StringBuilder summary = new StringBuilder("goal=").append(goal);
        if (!testClass.isBlank()) {
            summary.append(", test=").append(testClass);
        }
        if (Boolean.TRUE.equals(args.get("clean"))) {
            summary.append(", clean");
        }
        return summary.toString();
    }

    private static String shortValue(Object value) {
        if (value == null) {
            return "";
        }
        String text = String.valueOf(value).replace('\n', ' ').replace('\r', ' ');
        if (text.length() <= MAX_SUMMARY_VALUE_LENGTH) {
            return text;
        }
        return text.substring(0, MAX_SUMMARY_VALUE_LENGTH - 1) + "…";
    }

    private static int length(Object value) {
        return value instanceof String text ? text.length() : 0;
    }

    private record ToolExecution(String result, boolean operationExecuted) {
    }
}
