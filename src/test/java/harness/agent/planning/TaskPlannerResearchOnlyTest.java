package harness.agent.planning;

import harness.api.ChatClient;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.model.FunctionCall;
import harness.model.ToolCall;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskPlannerResearchOnlyTest {

    private static final String MODEL = "research-only-planner-test";

    @Test
    void shouldReturnNoExecutionPlanWhenResearchAlreadyAnswersInformationalRequest() throws IOException {
        CapturingClient client = new CapturingClient(Map.of(
                "steps", List.of(), "files_to_change", List.of()));

        AgentPlan plan = new TaskPlanner(client, MODEL).createPlan(
                "Read the named file twice and tell me whether its contents match.",
                "Both read_file calls succeeded and returned byte-for-byte identical content.");

        assertFalse(plan.requiresExecution());
        assertTrue(plan.steps().isEmpty());
        assertTrue(plan.allowedFileChanges().isEmpty());
        assertTrue(plan.toPromptText().contains("No execution required"));
        String systemPrompt = client.request.messages().getFirst().content();
        assertTrue(systemPrompt.contains("empty steps array"));
        assertTrue(systemPrompt.contains("without plan approval or an execution Agent"));
        assertTrue(systemPrompt.contains("Research actually completed with the required approval"));
    }

    @Test
    void shouldRejectResearchOnlyPlanThatContainsFileMutationScope() {
        CapturingClient client = new CapturingClient(Map.of(
                "steps", List.of(), "files_to_change", List.of("src/main/java/demo/Summarizer.java")));

        assertThrows(IOException.class, () -> new TaskPlanner(client, MODEL).createPlan(
                "Read a file", "The file was read successfully."));
    }

    private static final class CapturingClient implements ChatClient {
        private final Map<String, Object> arguments;
        private ChatRequest request;

        private CapturingClient(Map<String, Object> arguments) {
            this.arguments = arguments;
        }

        @Override
        public String model() {
            return MODEL;
        }

        @Override
        public ChatResponse chat(ChatRequest request) {
            this.request = request;
            ToolCall call = new ToolCall("plan-noop", new FunctionCall(0, "submit_plan", arguments));
            return new ChatResponse(MODEL,
                    new ChatMessage("assistant", null, null, null, null, List.of(call)), true);
        }
    }
}
