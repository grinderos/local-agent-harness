package harness.application.task;

import harness.agent.budget.TaskBudget;
import harness.agent.planning.AgentPlan;
import harness.api.ChatClient;
import harness.application.session.ChatSession;
import harness.application.session.PlanCommand;
import harness.application.session.SessionPlanState;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.execution.CommandExecutor;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.model.FunctionCall;
import harness.model.ToolCall;
import harness.tools.WorkspaceToolRegistryFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

class PlanTaskServiceSessionContextTest {

    private static final String MODEL = "plan-context-test-model";

    @TempDir
    Path workspace;

    @Test
    void shouldProvideRevisionDirectivePreviousPlanAndChronologicalHistoryToPlanner() throws IOException {
        RecordingChatClient client = new RecordingChatClient();
        var provider = (harness.api.ChatClientProvider) settings -> client;
        CommandExecutor executor = (command, directory, timeout) ->
                new CommandExecutor.Result(0, "BUILD SUCCESS", false, false);
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(executor, request -> true);
        WorkspaceResearchService researchService = new WorkspaceResearchService(provider, registryFactory, 5);
        PlanTaskService planTaskService = new PlanTaskService(provider, researchService);
        ChatSession session = ChatSession.create(RunMode.AGENT, workspace,
                ModelSettings.defaultsFor(ModelProvider.OLLAMA));
        AgentPlan previousPlan = new AgentPlan(
                List.of(new AgentPlan.Step(1, "Implement the current service change")),
                List.of("src/main/java/demo/Service.java"));
        SessionPlanState previous = SessionPlanState.draft(
                "Implement original objective", previousPlan, "Original research findings", List.of("read_file"))
                .approve();
        List<ChatMessage> history = List.of(
                ChatMessage.user("User previously requested constructor injection"),
                ChatMessage.assistant("That decision was applied and verified")
        );

        planTaskService.createPlan(
                session, "Add a focused integration test",
                new WorkspaceResearchResult("Observed the existing integration-test conventions.", List.of("read_file")),
                history, previous, PlanCommand.UPDATE, TaskBudget.unlimited());

        String plannerInput = client.requests.getFirst().messages().get(1).content();
        assertTrue(plannerInput.contains("UPDATE_CURRENT_PLAN"));
        assertTrue(plannerInput.contains("Implement original objective"));
        assertTrue(plannerInput.contains("Implement the current service change"));
        assertTrue(plannerInput.contains("User previously requested constructor injection"));
        assertTrue(plannerInput.contains("That decision was applied and verified"));
        assertTrue(plannerInput.contains("Add a focused integration test"));
        assertTrue(plannerInput.contains("Observed the existing integration-test conventions"));
    }

    private static final class RecordingChatClient implements ChatClient {
        private final List<ChatRequest> requests = new ArrayList<>();

        @Override
        public String model() {
            return MODEL;
        }

        @Override
        public ChatResponse chat(ChatRequest request) {
            requests.add(request);
            ToolCall call = new ToolCall("plan-call", new FunctionCall(0, "submit_plan", Map.of(
                    "steps", List.of(Map.of("id", 1, "description", "Add an integration test")),
                    "files_to_change", List.of("src/test/java/demo/ServiceIntegrationTest.java")
            )));
            return new ChatResponse(MODEL,
                    new ChatMessage("assistant", null, null, null, null, List.of(call)), true);
        }
    }
}
