package harness.agent;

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
import harness.tools.ToolCapability;
import harness.tools.ToolPolicy;
import harness.tools.ToolRegistry;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentConversationCompactionTest {

    private static final String MODEL = "test-model";

    @Test
    void shouldCompactCompletedToolCycleBeforeNextAgentRequest() throws IOException {
        RecordingChatClient client = new RecordingChatClient();
        LargeReadTool tool = new LargeReadTool();
        Agent agent = new Agent(
                client,
                new ToolRegistry(List.of(tool)),
                MODEL,
                5,
                ToolPolicy.forMode(RunMode.AGENT),
                null,
                AgentExecutionListener.noOp(),
                new ContextManager(3_200, 2_500)
        );

        String result = agent.run("Inspect the project and report the relevant findings.");

        assertEquals("Task completed after compacting history.", result);
        assertEquals(2, tool.invocations);
        assertTrue(client.requests.stream().anyMatch(request -> request.tools().isEmpty()),
                "A bounded, tool-free summarization request should be sent");
        ChatRequest finalAgentRequest = client.requests.getLast();
        assertEquals(1, finalAgentRequest.tools().size());
        assertTrue(finalAgentRequest.messages().stream()
                .anyMatch(message -> message.content() != null
                        && message.content().contains("Harness historical context summary")));
    }

    private static final class RecordingChatClient implements ChatClient {
        private final List<ChatRequest> requests = new ArrayList<>();
        private int agentResponses;

        @Override
        public String model() {
            return MODEL;
        }

        @Override
        public ChatResponse chat(ChatRequest request) {
            requests.add(request);
            if (request.tools().isEmpty()) {
                return new ChatResponse(MODEL,
                        ChatMessage.assistant("Summary: first inspection completed; tool output contained source details."), true);
            }
            agentResponses++;
            if (agentResponses <= 2) {
                return new ChatResponse(MODEL, new ChatMessage("assistant", null, null, null, null,
                        List.of(new ToolCall("read-" + agentResponses,
                                new FunctionCall(0, "read_large", Map.of("path", "src/main/java/Example.java"))))), true);
            }
            return new ChatResponse(MODEL, ChatMessage.assistant("Task completed after compacting history."), true);
        }
    }

    private static final class LargeReadTool implements AgentTool {
        private int invocations;

        @Override
        public ToolCapability capability() {
            return ToolCapability.READ_WORKSPACE;
        }

        @Override
        public ToolDefinition definition() {
            return new ToolDefinition("function", new FunctionDefinition(
                    "read_large",
                    "Read a test resource",
                    Map.of("type", "object", "properties", Map.of(
                            "path", Map.of("type", "string")
                    ), "required", List.of("path"))
            ));
        }

        @Override
        public String execute(Map<String, Object> arguments) {
            invocations++;
            return "READ-RESULT-" + invocations + "-" + "x".repeat(2_000);
        }
    }
}
