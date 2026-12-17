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
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskPlannerTest {

    private static final String MODEL = "test-model";

    @Test
    void shouldCreatePlanUsingSubmitPlanToolAndReturnExactFileScope() throws IOException {
        Map<String, Object> arguments = Map.of(
                "steps", List.of(
                        Map.of("id", 1, "description", "Inspect project structure"),
                        Map.of("id", 2, "description", "Implement requested changes"),
                        Map.of("id", 3, "description", "Run tests")
                ),
                "files_to_change", List.of("src\\main\\java\\Example.java")
        );
        FakeChatClient client = new FakeChatClient(planningResponse("submit_plan", arguments));
        TaskPlanner planner = new TaskPlanner(client, MODEL);

        AgentPlan plan = planner.createPlan("Implement a new service");

        assertEquals(3, plan.steps().size());
        assertEquals("Inspect project structure", plan.steps().get(0).description());
        assertEquals("Implement requested changes", plan.steps().get(1).description());
        assertEquals("Run tests", plan.steps().get(2).description());
        assertEquals(List.of("src/main/java/Example.java"), plan.allowedFileChanges());
        assertTrue(plan.toPromptText().contains("Files allowed to change:\n- src/main/java/Example.java"));
        assertEquals(1, client.requests.size());

        ChatRequest request = client.requests.getFirst();
        assertEquals(MODEL, request.model());
        assertEquals(2, request.messages().size());
        assertEquals("system", request.messages().get(0).role());
        assertEquals("user", request.messages().get(1).role());
        assertEquals(1, request.tools().size());
        assertEquals("submit_plan", request.tools().getFirst().function().name());
        assertTrue(request.tools().getFirst().function().parameters().toString().contains("files_to_change"));
    }

    @Test
    void shouldRejectResponseWithoutToolCall() {
        FakeChatClient client = new FakeChatClient(
                new ChatResponse(MODEL, ChatMessage.assistant("Here is a plan"), true));
        TaskPlanner planner = new TaskPlanner(client, MODEL);
        assertThrows(IOException.class, () -> planner.createPlan("Implement a service"));
    }

    @Test
    void shouldRejectUnexpectedToolCall() {
        FakeChatClient client = new FakeChatClient(planningResponse("read_file", Map.of()));
        TaskPlanner planner = new TaskPlanner(client, MODEL);
        assertThrows(IOException.class, () -> planner.createPlan("Implement a service"));
    }

    @Test
    void shouldRejectMissingSteps() {
        FakeChatClient client = new FakeChatClient(planningResponse("submit_plan", Map.of()));
        TaskPlanner planner = new TaskPlanner(client, MODEL);
        assertThrows(IOException.class, () -> planner.createPlan("Implement a service"));
    }

    @Test
    void shouldRejectDuplicateStepIds() {
        Map<String, Object> arguments = Map.of(
                "steps", List.of(
                        Map.of("id", 1, "description", "Inspect project"),
                        Map.of("id", 1, "description", "Implement changes")
                ),
                "files_to_change", List.of()
        );
        FakeChatClient client = new FakeChatClient(planningResponse("submit_plan", arguments));
        TaskPlanner planner = new TaskPlanner(client, MODEL);
        assertThrows(IOException.class, () -> planner.createPlan("Implement a service"));
    }

    @Test
    void shouldRejectMoreThanMaximumNumberOfSteps() {
        List<Map<String, Object>> steps = new ArrayList<>();
        for (int i = 1; i <= AgentPlan.MAX_STEPS + 1; i++) {
            steps.add(Map.of("id", i, "description", "Step " + i));
        }
        FakeChatClient client = new FakeChatClient(planningResponse("submit_plan", Map.of(
                "steps", steps, "files_to_change", List.of())));
        TaskPlanner planner = new TaskPlanner(client, MODEL);
        assertThrows(IOException.class, () -> planner.createPlan("Implement a service"));
    }

    @Test
    void shouldRejectFileScopeWithParentTraversal() {
        FakeChatClient client = new FakeChatClient(planningResponse("submit_plan", Map.of(
                "steps", List.of(Map.of("id", 1, "description", "Modify the source")),
                "files_to_change", List.of("../pom.xml"))));
        TaskPlanner planner = new TaskPlanner(client, MODEL);
        assertThrows(IOException.class, () -> planner.createPlan("Modify the source"));

        FakeChatClient gitMetadataClient = new FakeChatClient(planningResponse("submit_plan", Map.of(
                "steps", List.of(Map.of("id", 1, "description", "Modify Git metadata")),
                "files_to_change", List.of(".git/config"))));
        TaskPlanner gitMetadataPlanner = new TaskPlanner(gitMetadataClient, MODEL);
        assertThrows(IOException.class, () -> gitMetadataPlanner.createPlan("Modify Git metadata"));
    }

    @Test
    void shouldTreatMissingFileScopeAsNoAuthorizedMutations() throws IOException {
        FakeChatClient client = new FakeChatClient(planningResponse("submit_plan", Map.of(
                "steps", List.of(Map.of("id", 1, "description", "Inspect the project"))
        )));
        TaskPlanner planner = new TaskPlanner(client, MODEL);
        AgentPlan plan = planner.createPlan("Inspect the project");
        assertTrue(plan.allowedFileChanges().isEmpty());
        assertTrue(plan.toPromptText().contains("none (file mutations are not authorized)"));
    }

    private static ChatResponse planningResponse(String toolName, Map<String, Object> arguments) {
        ToolCall toolCall = new ToolCall("plan-call-1", new FunctionCall(0, toolName, arguments));
        ChatMessage message = new ChatMessage("assistant", null, null, null, null, List.of(toolCall));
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
