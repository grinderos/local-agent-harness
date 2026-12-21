package harness.application.task;

import harness.agent.budget.TaskBudgetSettings;
import harness.api.ChatClient;
import harness.application.approval.ApprovalHandler;
import harness.application.event.ApplicationEvent;
import harness.application.event.TaskStateChangedEvent;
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

class TaskManagerAgentIterationLimitTest {

    private static final String MODEL = "task-limit-test-model";
    private static final String TASK = "Implement a small change";

    @TempDir
    Path workspace;

    @Test
    void shouldMarkAgentTaskFailedWhenExecutionReachesIterationLimit() {
        FakeChatClient client = new FakeChatClient(
                toolCallResponse("list_directory", Map.of("path", ".")),
                finalResponse("The workspace is ready for the task."),
                planResponse(),
                toolCallResponse("unknown_tool", Map.of()),
                toolCallResponse("unknown_tool", Map.of()),
                toolCallResponse("unknown_tool", Map.of()),
                toolCallResponse("unknown_tool", Map.of()),
                toolCallResponse("unknown_tool", Map.of())
        );
        var provider = (harness.api.ChatClientProvider) settings -> client;
        ApprovalHandler approveAll = request -> true;
        CommandExecutor commandExecutor = (command, directory, timeout) ->
                new CommandExecutor.Result(0, "BUILD SUCCESS", false, false);
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(
                commandExecutor, approveAll
        );
        WorkspaceResearchService researchService = new WorkspaceResearchService(provider, registryFactory, 5);
        PlanTaskService planTaskService = new PlanTaskService(provider, researchService);
        AgentTaskServiceFactory agentFactory = new AgentTaskServiceFactory(provider, registryFactory, 5);
        InMemoryTaskRepository repository = new InMemoryTaskRepository();
        List<ApplicationEvent> events = new ArrayList<>();
        // This test targets the Agent iteration cap, not repeated-call protection.
        // Raise the per-identical-call allowance so the same unknown tool can be
        // returned through all four dispatchable iterations.
        TaskManager manager = new TaskManager(
                planTaskService,
                agentFactory,
                approveAll,
                repository,
                events::add,
                new TaskBudgetSettings(Duration.ofMinutes(5), 100, 5)
        );
        ChatSession session = ChatSession.create(
                RunMode.AGENT, workspace, ModelSettings.defaultsFor(ModelProvider.OLLAMA)
        );

        IOException exception = assertThrows(IOException.class, () -> manager.executeAgentTask(session, TASK));

        assertTrue(exception.getMessage().contains("iteration limit"));
        TaskSnapshot stored = repository.findBySessionId(session.id()).getFirst();
        assertEquals(TaskState.FAILED, stored.state());
        assertEquals("Agent execution did not complete within the configured iteration limit", stored.failure());
        List<TaskState> states = events.stream()
                .filter(TaskStateChangedEvent.class::isInstance)
                .map(TaskStateChangedEvent.class::cast)
                .map(TaskStateChangedEvent::newState)
                .toList();
        assertEquals(List.of(
                TaskState.NEW,
                TaskState.RESEARCHING,
                TaskState.PLANNING,
                TaskState.WAITING_APPROVAL,
                TaskState.RUNNING,
                TaskState.FAILED
        ), states);
        assertEquals(8, client.requests.size(), "Research, planning and five execution iterations are expected");
    }

    private static ChatResponse toolCallResponse(String toolName, Map<String, Object> arguments) {
        ToolCall call = new ToolCall("limit-call", new FunctionCall(0, toolName, arguments));
        return new ChatResponse(MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(call)), true);
    }

    private static ChatResponse planResponse() {
        ToolCall call = new ToolCall("plan-call", new FunctionCall(0, "submit_plan", Map.of(
                "steps", List.of(Map.of("id", 1, "description", "Make the requested change"))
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
