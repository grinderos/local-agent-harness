package harness.agent.planning;

import harness.api.ChatClient;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.model.FunctionCall;
import harness.model.ToolCall;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TaskPlannerTest {

    private static final String MODEL = "test-model";

    @Test
    void shouldCreatePlanUsingSubmitPlanTool() throws IOException {
        // Arrange
        Map<String, Object> arguments = Map.of(
                "steps",
                List.of(
                        Map.of(
                                "id", 1,
                                "description", "Inspect project structure"
                        ),
                        Map.of(
                                "id", 2,
                                "description", "Implement requested changes"
                        ),
                        Map.of(
                                "id", 3,
                                "description", "Run tests"
                        )
                )
        );

        FakeChatClient client = new FakeChatClient(planningResponse("submit_plan", arguments));

        TaskPlanner planner = new TaskPlanner(client, MODEL);

        // Act
        AgentPlan plan = planner.createPlan("Implement a new service");

        // Assert
        assertEquals(3, plan.steps().size());
        assertEquals("Inspect project structure", plan.steps().get(0).description());
        assertEquals("Implement requested changes", plan.steps().get(1).description());
        assertEquals("Run tests", plan.steps().get(2).description());

        String expectedPlan =
                """
                1. Inspect project structure
                2. Implement requested changes
                3. Run tests""";
        assertEquals(expectedPlan, plan.toPromptText());
        assertEquals(1, client.requests.size());

        ChatRequest request = client.requests.getFirst();

        assertEquals(MODEL, request.model());
        assertEquals(2, request.messages().size());
        assertEquals("system", request.messages().get(0).role());
        assertEquals("user", request.messages().get(1).role());

        // На этапе планирования доступен только submit_plan.
        assertEquals(1, request.tools().size());
        assertEquals("submit_plan", request.tools().getFirst().function().name());
    }

    @Test
    void shouldRejectResponseWithoutToolCall() {
        // Arrange
        FakeChatClient client = new FakeChatClient(
                new ChatResponse(MODEL, ChatMessage.assistant("Here is a plan"), true)
        );

        TaskPlanner planner = new TaskPlanner(client, MODEL);

        // Act & Assert
        assertThrows(IOException.class, () -> planner.createPlan("Implement a service"));
    }

    @Test
    void shouldRejectUnexpectedToolCall() {
        // Arrange
        FakeChatClient client = new FakeChatClient(planningResponse("read_file", Map.of()));

        TaskPlanner planner = new TaskPlanner(client, MODEL);

        // Act & Assert
        assertThrows(IOException.class, () -> planner.createPlan("Implement a service"));
    }

    @Test
    void shouldRejectMissingSteps() {
        // Arrange
        FakeChatClient client = new FakeChatClient(planningResponse("submit_plan", Map.of()));

        TaskPlanner planner = new TaskPlanner(client, MODEL);

        // Act & Assert
        assertThrows(IOException.class, () -> planner.createPlan("Implement a service"));
    }

    @Test
    void shouldRejectDuplicateStepIds() {
        // Arrange
        Map<String, Object> arguments = Map.of(
                "steps",
                List.of(
                        Map.of(
                                "id", 1,
                                "description", "Inspect project"
                        ),
                        Map.of(
                                "id", 1,
                                "description", "Implement changes"
                        )
                )
        );

        FakeChatClient client = new FakeChatClient(planningResponse("submit_plan", arguments));

        TaskPlanner planner = new TaskPlanner(client, MODEL);

        // Act & Assert
        assertThrows(IOException.class, () -> planner.createPlan("Implement a service"));
    }

    @Test
    void shouldRejectMoreThanMaximumNumberOfSteps() {
        // Arrange
        List<Map<String, Object>> steps = new ArrayList<>();

        for (int i = 1; i <= AgentPlan.MAX_STEPS + 1; i++) {
            steps.add(Map.of("id", i, "description", "Step " + i));
        }

        FakeChatClient client = new FakeChatClient(planningResponse("submit_plan", Map.of("steps", steps)));

        TaskPlanner planner = new TaskPlanner(client, MODEL);

        // Act & Assert
        assertThrows(IOException.class, () -> planner.createPlan("Implement a service"));
    }

    private static ChatResponse planningResponse(String toolName, Map<String, Object> arguments) {
        ToolCall toolCall = new ToolCall(
                "plan-call-1",
                new FunctionCall(
                        0,
                        toolName,
                        arguments
                )
        );

        ChatMessage message = new ChatMessage(
                "assistant",
                null,
                null,
                null,
                null,
                List.of(toolCall)
        );

        return new ChatResponse(MODEL, message, true);
    }

    private static class FakeChatClient implements ChatClient {

        private final ChatResponse response;
        private final List<ChatRequest> requests = new ArrayList<>();

        private FakeChatClient(ChatResponse response) {
            this.response = response;
        }

        @Override
        public String model() {
            return MODEL;
        }

        @Override
        public ChatResponse chat(ChatRequest request) {
            requests.add(request);
            return response;
        }
    }
}
