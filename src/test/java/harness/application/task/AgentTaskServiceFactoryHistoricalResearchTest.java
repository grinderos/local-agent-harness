package harness.application.task;

import harness.agent.budget.TaskBudget;
import harness.agent.context.AgentConversationContext;
import harness.agent.event.AgentExecutionListener;
import harness.agent.planning.AgentPlan;
import harness.api.ChatClient;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.application.approval.ApprovalHandler;
import harness.application.session.ChatSession;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.execution.CommandExecutor;
import harness.model.ChatMessage;
import harness.tools.WorkspaceToolRegistryFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentTaskServiceFactoryHistoricalResearchTest {

    private static final String MODEL = "agent-historical-research-test";

    @TempDir
    Path workspace;

    @Test
    void shouldTellExecutionAgentThatImportedResearchIsHistoricalAndMustBeRefreshed() throws Exception {
        CapturingClient client = new CapturingClient();
        CommandExecutor unusedExecutor = (command, directory, timeout) -> {
            throw new AssertionError("No command is expected in this prompt test");
        };
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(
                unusedExecutor, ApprovalHandler.denyAll());
        AgentTaskServiceFactory factory = new AgentTaskServiceFactory(settings -> client, registryFactory, 5);
        ChatSession session = ChatSession.create(
                RunMode.AGENT, workspace, ModelSettings.defaultsFor(ModelProvider.OLLAMA));
        String oldSummary = "HISTORICAL BUILD FAILED: Summarizer.add previously returned left - right.";
        WorkspaceResearchResult research = new WorkspaceResearchResult(
                oldSummary, List.of("maven", "read_file"), new AgentConversationContext());
        AgentPlan plan = new AgentPlan(
                List.of(new AgentPlan.Step(1, "Create the requested new utility class")),
                List.of("src/main/java/demo/Divider.java"));

        factory.executeApprovedTask(
                session, "Create Divider with a divide method.", research, plan,
                TaskBudget.unlimited(), ApprovalHandler.denyAll(), AgentExecutionListener.noOp(), null);

        String request = client.request.messages().stream()
                .filter(message -> "user".equals(message.role()))
                .map(ChatMessage::content)
                .filter(content -> content != null && content.contains("User task (primary instruction"))
                .findFirst().orElseThrow();

        assertTrue(request.contains("imported or historical evidence"));
        assertTrue(request.contains("not a current observation"));
        assertTrue(request.contains("Refresh files/build state before relying on it"));
        assertTrue(request.contains(oldSummary));
        assertTrue(request.contains("The current user request is the primary instruction"));
        assertTrue(request.contains("A historical BUILD FAILED does not describe the current workspace"));
    }

    private static final class CapturingClient implements ChatClient {
        private ChatRequest request;

        @Override
        public String model() {
            return MODEL;
        }

        @Override
        public ChatResponse chat(ChatRequest request) throws IOException {
            this.request = request;
            return new ChatResponse(MODEL, ChatMessage.assistant("Task complete."), true);
        }
    }
}
