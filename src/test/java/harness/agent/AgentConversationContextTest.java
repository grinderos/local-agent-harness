package harness.agent;

import harness.agent.budget.TaskBudget;
import harness.agent.context.AgentConversationContext;
import harness.agent.context.ContextManager;
import harness.agent.event.AgentExecutionListener;
import harness.api.ChatClient;
import harness.cancellation.CancellationToken;
import harness.config.RunMode;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.model.FunctionCall;
import harness.model.FunctionDefinition;
import harness.model.ToolCall;
import harness.model.ToolDefinition;
import harness.tools.AgentTool;
import harness.tools.ToolCapability;
import harness.tools.ToolPolicy;
import harness.tools.ToolRegistry;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentConversationContextTest {

    private static final String MODEL = "shared-context-test";
    private static final String FILE_CONTENT = "package demo;\nclass Summarizer { int add(int a, int b) { return a + b; } }";

    @Test
    void shouldMoveFinalResearchSummaryIntoHistoricalMarkerWithoutDuplicatingIt() {
        AgentConversationContext context = new AgentConversationContext();
        String summary = "The workspace is a Maven project with src/main and src/test.";
        String fileContent = "package demo; class Example {}";
        ToolCall readCall = new ToolCall("research-read", new FunctionCall(0, "read_file",
                Map.of("path", "src/main/java/demo/Example.java")));
        context.replaceMessages(List.of(
                ChatMessage.user("Original research-only prompt with read-only restrictions."),
                new ChatMessage("assistant", null, null, null, null, List.of(readCall)),
                ChatMessage.tool("read_file", "research-read", fileContent),
                ChatMessage.assistant(summary)
        ));

        context.prepareForExecution(summary);

        assertTrue(context.messages().getFirst().content().contains(summary));
        assertTrue(context.messages().getFirst().content().contains("historical"));
        assertFalse(context.messages().stream().anyMatch(message ->
                "assistant".equals(message.role()) && summary.equals(message.content())),
                "The final Research answer must be moved, not duplicated");
        assertEquals(fileContent, context.messages().get(2).content(),
                "Full tool evidence remains available for cross-phase deduplication");
        assertEquals(3, context.messages().size());

        context.prepareForExecution("A different summary must be ignored after preparation");
        assertEquals(3, context.messages().size(), "Preparation must be idempotent");
        assertTrue(context.messages().getFirst().content().contains(summary));
    }

    @Test
    void shouldShareResearchTranscriptAndDeduplicationAcrossAgentPhases() throws IOException {
        AgentConversationContext context = new AgentConversationContext();
        TaskBudget budget = new TaskBudget(Duration.ofMinutes(1), 10, 2);

        RecordingClient researchClient = new RecordingClient(
                toolResponse("research-read-1"),
                toolResponse("research-read-2"),
                finalResponse("Research read the requested source twice; the contents matched.")
        );
        SequenceReadTool researchTool = new SequenceReadTool(FILE_CONTENT, FILE_CONTENT);
        Agent researcher = newAgent(researchClient, researchTool, budget);

        AgentRunResult research = researcher.runWithResult(
                "Research the requested source file.", null, context);

        assertTrue(research.completed());
        assertEquals(2, researchTool.invocations);
        assertTrue(context.messages().stream().anyMatch(message ->
                "tool".equals(message.role()) && FILE_CONTENT.equals(message.content())));

        RecordingClient executionClient = new RecordingClient(
                toolResponse("execution-read-1"),
                finalResponse("Execution reused the earlier file result.")
        );
        SequenceReadTool executionTool = new SequenceReadTool(FILE_CONTENT);
        Agent executor = newAgent(executionClient, executionTool, budget);

        AgentRunResult execution = executor.runWithResult(
                "Continue the approved task using the Research evidence.", null, context);

        assertTrue(execution.completed());
        assertEquals(1, executionTool.invocations, "The execution tool still performs a fresh read");
        assertEquals(3, budget.toolCallsUsed(), "The total tool-call budget remains shared across phases");

        List<ChatMessage> readResults = executionClient.requests.getLast().messages().stream()
                .filter(message -> "tool".equals(message.role()) && "read_file".equals(message.toolName()))
                .toList();
        assertEquals(3, readResults.size(), "Both research results and the execution result remain in the transcript");
        assertEquals(1, readResults.stream().filter(message -> FILE_CONTENT.equals(message.content())).count(),
                "The complete file content is sent only once in the combined Agent context");
        assertTrue(readResults.get(1).content().contains("HARNESS_TOOL_RESULT_REFERENCE"));
        assertTrue(readResults.get(2).content().contains("HARNESS_TOOL_RESULT_REFERENCE"));
        assertTrue(executionClient.requests.getFirst().messages().stream()
                .anyMatch(message -> "user".equals(message.role())
                        && message.content().contains("Continue the approved task")));
    }

    private static Agent newAgent(RecordingClient client, SequenceReadTool tool, TaskBudget budget) {
        return new Agent(client, new ToolRegistry(List.of(tool)), MODEL, 5,
                ToolPolicy.forMode(RunMode.AGENT), null, AgentExecutionListener.noOp(),
                ContextManager.defaults(), budget);
    }

    private static ChatResponse toolResponse(String callId) {
        ToolCall call = new ToolCall(callId,
                new FunctionCall(0, "read_file", Map.of("path", "src/main/java/demo/Summarizer.java")));
        return new ChatResponse(MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(call)), true);
    }

    private static ChatResponse finalResponse(String content) {
        return new ChatResponse(MODEL, ChatMessage.assistant(content), true);
    }

    private static final class RecordingClient implements ChatClient {
        private final Queue<ChatResponse> responses = new ArrayDeque<>();
        private final List<ChatRequest> requests = new ArrayList<>();

        private RecordingClient(ChatResponse... responses) {
            this.responses.addAll(List.of(responses));
        }

        @Override
        public String model() {
            return MODEL;
        }

        @Override
        public ChatResponse chat(ChatRequest request) throws IOException {
            requests.add(request);
            ChatResponse response = responses.poll();
            if (response == null) {
                throw new IOException("No scripted response remains for the Agent phase");
            }
            return response;
        }

        @Override
        public ChatResponse chat(ChatRequest request, CancellationToken cancellationToken) throws IOException {
            cancellationToken.throwIfCancellationRequested();
            return chat(request);
        }
    }

    private static final class SequenceReadTool implements AgentTool {
        private final Queue<String> results = new ArrayDeque<>();
        private int invocations;

        private SequenceReadTool(String... results) {
            this.results.addAll(List.of(results));
        }

        @Override
        public ToolCapability capability() {
            return ToolCapability.READ_WORKSPACE;
        }

        @Override
        public ToolDefinition definition() {
            return new ToolDefinition("function", new FunctionDefinition(
                    "read_file", "Read a workspace file", Map.of(
                    "type", "object", "properties", Map.of(
                    "path", Map.of("type", "string")), "required", List.of("path"))));
        }

        @Override
        public String execute(Map<String, Object> arguments) {
            invocations++;
            String result = results.poll();
            if (result == null) {
                throw new IllegalStateException("No read result configured for invocation " + invocations);
            }
            return result;
        }
    }
}
