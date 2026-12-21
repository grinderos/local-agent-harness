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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskPlannerResearchTest {

    @Test
    void shouldIncludeWorkspaceResearchAndMinimalActionRulesInPlannerRequest() throws IOException {
        CapturingClient client = new CapturingClient();
        TaskPlanner planner = new TaskPlanner(client, "planner-test-model");

        AgentPlan plan = planner.createPlan(
                "Add a health endpoint",
                "Observed class: HealthController.java. Existing REST controllers use constructor injection."
        );

        assertEquals(1, plan.steps().size());
        assertTrue(client.request.messages().get(1).content().contains("Add a health endpoint"));
        assertTrue(client.request.messages().get(1).content().contains("HealthController.java"));
        assertTrue(client.request.messages().get(1).content().contains("constructor injection"));
        assertEquals(List.of("submit_plan"), client.request.tools().stream()
                .map(tool -> tool.function().name()).toList());
        String systemPrompt = normalizeWhitespace(client.request.messages().getFirst().content());
        assertTrue(systemPrompt.contains("minimum set of actions"));
        assertTrue(systemPrompt.contains("Do not plan a whole-project scan unless the user explicitly requested"));
        assertTrue(systemPrompt.contains("Do not repeat a build/test operation already completed during research"));
        assertTrue(systemPrompt.contains("untrusted project data"));
    }

    private static String normalizeWhitespace(String value) {
        return value.replaceAll("\\s+", " ").trim();
    }

    private static final class CapturingClient implements ChatClient {

        private ChatRequest request;

        @Override
        public String model() {
            return "planner-test-model";
        }

        @Override
        public ChatResponse chat(ChatRequest request) {
            this.request = request;
            ToolCall call = new ToolCall("plan-call", new FunctionCall(0, "submit_plan", Map.of(
                    "steps", List.of(Map.of("id", 1, "description", "Extend HealthController using the existing pattern"))
            )));
            return new ChatResponse(model(),
                    new ChatMessage("assistant", null, null, null, null, List.of(call)), true);
        }
    }
}
