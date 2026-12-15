package harness.agent;

import harness.agent.budget.TaskBudget;
import harness.agent.budget.TaskBudgetExceededException;
import harness.agent.context.ContextManager;
import harness.agent.event.AgentExecutionListener;
import harness.api.ChatClient;
import harness.config.RunMode;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.model.FunctionCall;
import harness.model.FunctionDefinition;
import harness.model.ToolCall;
import harness.model.ToolDefinition;
import harness.tools.AgentTool;
import harness.tools.ToolPolicy;
import harness.tools.ToolRegistry;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AgentTaskBudgetTest {

    private static final String MODEL = "agent-budget-test";

    @Test
    void shouldStopBeforeDispatchingThirdIdenticalToolCall() {
        FakeChatClient client = new FakeChatClient(
                toolResponse("call-1", Map.of("path", "src/Main.java")),
                toolResponse("call-2", Map.of("path", "src/Main.java")),
                toolResponse("call-3", Map.of("path", "src/Main.java"))
        );
        CountingTool tool = new CountingTool();
        TaskBudget budget = new TaskBudget(Duration.ofMinutes(1), 10, 2);
        Agent agent = createAgent(client, tool, budget);

        assertThrows(TaskBudgetExceededException.class, () -> agent.runWithResult("Inspect the file"));

        assertEquals(2, tool.invocations.get());
        assertEquals(2, budget.toolCallsUsed());
        assertEquals(3, client.requests.size());
    }

    @Test
    void shouldRejectOversizedToolBatchBeforeDispatchingAnyMember() {
        FakeChatClient client = new FakeChatClient(new ChatResponse(
                MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(
                        toolCall("call-1", Map.of("path", "A.java")),
                        toolCall("call-2", Map.of("path", "B.java"))
                )),
                true
        ));
        CountingTool tool = new CountingTool();
        TaskBudget budget = new TaskBudget(Duration.ofMinutes(1), 1, 2);
        Agent agent = createAgent(client, tool, budget);

        assertThrows(TaskBudgetExceededException.class, () -> agent.runWithResult("Inspect two files"));

        assertEquals(0, tool.invocations.get());
        assertEquals(0, budget.toolCallsUsed());
        assertEquals(1, client.requests.size());
    }

    private static Agent createAgent(FakeChatClient client, CountingTool tool, TaskBudget budget) {
        return new Agent(
                client,
                new ToolRegistry(List.of(tool)),
                MODEL,
                10,
                ToolPolicy.forMode(RunMode.AGENT),
                UUID.randomUUID(),
                AgentExecutionListener.noOp(),
                ContextManager.defaults(),
                budget
        );
    }

    private static ChatResponse toolResponse(String id, Map<String, Object> arguments) {
        return new ChatResponse(MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(toolCall(id, arguments))), true);
    }

    private static ToolCall toolCall(String id, Map<String, Object> arguments) {
        return new ToolCall(id, new FunctionCall(0, "read_file", arguments));
    }

    private static final class CountingTool implements AgentTool {
        private final AtomicInteger invocations = new AtomicInteger();

        @Override
        public ToolDefinition definition() {
            return new ToolDefinition(
                    "function",
                    new FunctionDefinition("read_file", "Read a file.", Map.of(
                            "type", "object",
                            "properties", Map.of("path", Map.of("type", "string")),
                            "required", List.of("path"),
                            "additionalProperties", false
                    ))
            );
        }

        @Override
        public String execute(Map<String, Object> arguments) {
            invocations.incrementAndGet();
            return "file contents";
        }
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
                throw new IOException("No fake response configured");
            }
            return response;
        }
    }
}
