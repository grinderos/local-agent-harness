package harness.application.task;

import harness.agent.budget.TaskBudgetSettings;
import harness.agent.context.ContextManager;
import harness.agent.event.AgentExecutionEvent;
import harness.agent.event.AgentExecutionListener;
import harness.api.ChatClient;
import harness.api.ChatClientProvider;
import harness.application.approval.ApprovalHandler;
import harness.application.event.ApplicationEventPublisher;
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
import harness.persistence.task.InMemoryTaskRepository;
import harness.tools.WorkspaceToolRegistryFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskManagerTaskBudgetTest {

    private static final String MODEL = "task-budget-workflow-test";
    private static final String TASK = "Inspect and update one Java class";
    private static final ModelSettings SETTINGS = ModelSettings.defaultsFor(ModelProvider.OLLAMA);

    @TempDir
    Path workspace;

    @Test
    void shouldShareOneToolCallBudgetAcrossResearchAndExecution() {
        FakeChatClient client = new FakeChatClient(
                toolCallResponse("research-call", "list_directory", Map.of("path", ".")),
                finalResponse("The workspace has a source tree."),
                planResponse(),
                toolCallResponse("execution-call", "list_directory", Map.of("path", "."))
        );
        List<AgentExecutionEvent> trace = new ArrayList<>();
        AgentExecutionListener listener = trace::add;
        ChatClientProvider provider = settings -> client;
        ApprovalHandler approveAll = request -> true;
        CommandExecutor commandExecutor = (command, directory, timeout) ->
                new CommandExecutor.Result(0, "BUILD SUCCESS", false, false);
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(
                commandExecutor, approveAll);
        WorkspaceResearchService researchService = new WorkspaceResearchService(
                provider, registryFactory, 5, listener, ContextManager.defaults());
        PlanTaskService planTaskService = new PlanTaskService(provider, researchService);
        AgentTaskServiceFactory agentFactory = new AgentTaskServiceFactory(
                provider, registryFactory, 5, listener, ContextManager.defaults());
        InMemoryTaskRepository repository = new InMemoryTaskRepository();
        TaskManager manager = new TaskManager(
                planTaskService,
                agentFactory,
                approveAll,
                repository,
                ApplicationEventPublisher.noOp(),
                new TaskBudgetSettings(Duration.ofSeconds(30), 1, 2)
        );
        ChatSession session = ChatSession.create(RunMode.AGENT, workspace, SETTINGS);

        assertThrows(IOException.class, () -> manager.executeAgentTask(session, TASK));

        TaskSnapshot stored = repository.findBySessionId(session.id()).getFirst();
        assertEquals(TaskState.FAILED, stored.state());
        assertTrue(stored.failure().contains("Task tool-call budget exceeded"));
        assertEquals(1, trace.stream()
                .filter(event -> event.type() == AgentExecutionEvent.Type.TOOL_COMPLETED)
                .count(), "Only the research tool should have been dispatched");
        assertEquals(4, client.requests.size());
    }

    private static ChatResponse toolCallResponse(String id, String name, Map<String, Object> arguments) {
        ToolCall call = new ToolCall(id, new FunctionCall(0, name, arguments));
        return new ChatResponse(MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(call)), true);
    }

    private static ChatResponse planResponse() {
        ToolCall call = new ToolCall("plan-call", new FunctionCall(0, "submit_plan", Map.of(
                "steps", List.of(Map.of("id", 1, "description", "Inspect the target source file"))
        )));
        return new ChatResponse(MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(call)), true);
    }

    private static ChatResponse finalResponse(String content) {
        return new ChatResponse(MODEL, ChatMessage.assistant(content), true);
    }

    private static final class FakeChatClient implements ChatClient {
        private final Queue<ChatResponse> responses = new ArrayDeque<>();
        private final List<ChatRequest> requests = new ArrayList<>();

        private FakeChatClient(ChatResponse... responses) {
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
                throw new IOException("No fake model response configured");
            }
            return response;
        }
    }
}
