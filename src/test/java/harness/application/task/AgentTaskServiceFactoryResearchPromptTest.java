package harness.application.task;

import harness.agent.budget.TaskBudget;
import harness.agent.event.AgentExecutionListener;
import harness.agent.planning.AgentPlan;
import harness.api.ChatClient;
import harness.application.approval.ApprovalHandler;
import harness.application.session.ChatSession;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.execution.CommandExecutor;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.tools.WorkspaceToolRegistryFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentTaskServiceFactoryResearchPromptTest {

    private static final String MODEL = "agent-research-prompt-test";

    @TempDir
    Path workspace;

    @Test
    void shouldTellExecutionAgentToReuseResearchAndAvoidUnnecessaryProjectScans() throws IOException {
        CapturingClient client = new CapturingClient();
        CommandExecutor unusedExecutor = (command, directory, timeout) -> {
            throw new AssertionError("No command is expected in this prompt test");
        };
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(
                unusedExecutor, ApprovalHandler.denyAll());
        AgentTaskServiceFactory factory = new AgentTaskServiceFactory(
                settings -> client, registryFactory, 5);
        ChatSession session = ChatSession.create(
                RunMode.AGENT, workspace, ModelSettings.defaultsFor(ModelProvider.OLLAMA));
        WorkspaceResearchResult research = new WorkspaceResearchResult(
                "Read only Calculator.java and CalculatorTest.java.", List.of("read_file"));
        AgentPlan approvedPlan = new AgentPlan(
                List.of(new AgentPlan.Step(1, "Fix Calculator.add")), List.of("src/main/java/demo/Calculator.java"));

        factory.executeApprovedTask(
                session,
                "Fix Calculator.add without changing its public signature.",
                research,
                approvedPlan,
                TaskBudget.unlimited(),
                ApprovalHandler.denyAll(),
                AgentExecutionListener.noOp(),
                null
        );

        String executionPrompt = normalizeWhitespace(client.request.messages().getFirst().content());
        assertTrue(executionPrompt.contains("minimum necessary tool calls and file reads"));
        assertTrue(executionPrompt.contains("Do not perform a project-wide scan"));
        assertTrue(executionPrompt.contains("open that path directly"));
        assertTrue(executionPrompt.contains("Reuse the research evidence"));
    }

    private static String normalizeWhitespace(String value) {
        return value.replaceAll("\\s+", " ").trim();
    }

    private static final class CapturingClient implements ChatClient {

        private ChatRequest request;

        @Override
        public String model() {
            return MODEL;
        }

        @Override
        public ChatResponse chat(ChatRequest request) {
            this.request = request;
            return new ChatResponse(MODEL, ChatMessage.assistant("Task complete."), true);
        }
    }
}
