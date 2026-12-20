package harness.application.task;

import harness.agent.context.AgentConversationContext;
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
import harness.model.FunctionCall;
import harness.model.ToolCall;
import harness.tools.WorkspaceToolRegistryFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentTaskServiceFactoryResearchContextTest {

    private static final String MODEL = "agent-shared-research-context-test";

    @TempDir
    Path workspace;

    @Test
    void shouldTellExecutionAgentToReuseImportedResearchToolResults() throws Exception {
        CapturingClient client = new CapturingClient();
        CommandExecutor unusedExecutor = (command, directory, timeout) -> {
            throw new AssertionError("No command is expected in this prompt test");
        };
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(
                unusedExecutor, ApprovalHandler.denyAll());
        AgentTaskServiceFactory factory = new AgentTaskServiceFactory(settings -> client, registryFactory, 5);
        ChatSession session = ChatSession.create(
                RunMode.AGENT, workspace, ModelSettings.defaultsFor(ModelProvider.OLLAMA));
        AgentConversationContext context = new AgentConversationContext();
        context.replaceMessages(List.of(
                ChatMessage.user("Research task"),
                new ChatMessage("assistant", null, null, null, null, List.of(
                        new ToolCall("research-call", new FunctionCall(0,
                                "read_file", Map.of("path", "src/main/java/demo/Calculator.java"))))),
                ChatMessage.tool("read_file", "research-call", "class Calculator {}"),
                ChatMessage.assistant("The requested source was inspected.")
        ));
        WorkspaceResearchResult research = new WorkspaceResearchResult(
                "Read only Calculator.java.", List.of("read_file"), context);
        AgentPlan plan = new AgentPlan(
                List.of(new AgentPlan.Step(1, "Fix Calculator.add")),
                List.of("src/main/java/demo/Calculator.java"));

        factory.executeApprovedTask(
                session, "Fix Calculator.add without changing its public signature.", research, plan,
                harness.agent.budget.TaskBudget.unlimited(), ApprovalHandler.denyAll(),
                AgentExecutionListener.noOp(), null);

        assertTrue(client.request.messages().stream().anyMatch(message ->
                "tool".equals(message.role()) && "class Calculator {}".equals(message.content())));
        assertTrue(client.request.messages().getFirst().content().contains("Completed Research phase transcript"));
        assertTrue(client.request.messages().getFirst().content().contains("Research-only phase rules"));
        assertFalse(client.request.messages().getFirst().content().contains("Research task"),
                "The old Research prompt must not remain an active user instruction");
        String executionPrompt = client.request.messages().stream()
                .filter(message -> "user".equals(message.role()))
                .map(ChatMessage::content)
                .filter(content -> content != null && content.contains("User task (primary instruction"))
                .findFirst().orElseThrow();
        executionPrompt = normalizeWhitespace(executionPrompt);
        assertTrue(executionPrompt.contains("already present in the historical transcript"));
        assertTrue(executionPrompt.contains("do not re-read unchanged files"));
        assertFalse(executionPrompt.contains("Read only Calculator.java."),
                "The research summary is already represented by the prior transcript and must not be duplicated");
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
