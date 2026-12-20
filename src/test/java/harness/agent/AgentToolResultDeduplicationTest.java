package harness.agent;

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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentToolResultDeduplicationTest {

    private static final String MODEL = "test-model";
    private static final String FILE_CONTENT = "package demo;\npublic class File {}";

    @Test
    void shouldSendIdenticalReadResultOnlyOnceInTheAgentConversation() throws IOException {
        ToolCall firstCall = call("read-1", "read_file", Map.of("path", "src/main/java/demo/File.java"));
        ToolCall secondCall = call("read-2", "read_file", Map.of("path", "src/main/java/demo/File.java"));
        RecordingChatClient client = new RecordingChatClient(
                toolResponse(firstCall),
                toolResponse(secondCall),
                finalResponse("Done")
        );
        CountingTool tool = new CountingTool("read_file", ToolCapability.READ_WORKSPACE, FILE_CONTENT, FILE_CONTENT);
        Agent agent = new Agent(client, new ToolRegistry(List.of(tool)), MODEL, 5,
                ToolPolicy.forMode(RunMode.AGENT));

        assertEquals("Done", agent.run("Inspect File.java"));

        assertEquals(2, tool.invocations, "The tool is executed again; only its repeated output is deduplicated");
        ChatRequest finalRequest = client.requests.getLast();
        List<ChatMessage> results = finalRequest.messages().stream()
                .filter(message -> "tool".equals(message.role()) && "read_file".equals(message.toolName()))
                .toList();
        assertEquals(2, results.size());
        assertEquals(FILE_CONTENT, results.getFirst().content());
        assertTrue(results.getLast().content().contains("read-1"));
        assertFalse(results.getLast().content().contains(FILE_CONTENT));
        assertEquals(1, results.stream().filter(message -> FILE_CONTENT.equals(message.content())).count());
    }

    @Test
    void shouldSendChangedReadResultInFull() throws IOException {
        ToolCall firstCall = call("read-1", "read_file", Map.of("path", "src/File.java"));
        ToolCall secondCall = call("read-2", "read_file", Map.of("path", "src/File.java"));
        RecordingChatClient client = new RecordingChatClient(
                toolResponse(firstCall), toolResponse(secondCall), finalResponse("Done")
        );
        CountingTool tool = new CountingTool("read_file", ToolCapability.READ_WORKSPACE,
                "class File { int version = 1; }", "class File { int version = 2; }");
        Agent agent = new Agent(client, new ToolRegistry(List.of(tool)), MODEL, 5,
                ToolPolicy.forMode(RunMode.AGENT));

        assertEquals("Done", agent.run("Read File.java twice"));

        List<ChatMessage> results = client.requests.getLast().messages().stream()
                .filter(message -> "tool".equals(message.role()) && "read_file".equals(message.toolName()))
                .toList();
        assertEquals("class File { int version = 1; }", results.getFirst().content());
        assertEquals("class File { int version = 2; }", results.getLast().content());
    }

    @Test
    void shouldDeduplicateGitInspectionResults() throws IOException {
        ToolCall firstCall = call("git-1", "git_status", Map.of());
        ToolCall secondCall = call("git-2", "git_status", Map.of());
        RecordingChatClient client = new RecordingChatClient(
                toolResponse(firstCall), toolResponse(secondCall), finalResponse("Done")
        );
        CountingTool tool = new CountingTool("git_status", ToolCapability.READ_GIT,
                "On branch feature/test\nworking tree clean", "On branch feature/test\nworking tree clean");
        Agent agent = new Agent(client, new ToolRegistry(List.of(tool)), MODEL, 5,
                ToolPolicy.forMode(RunMode.AGENT));

        assertEquals("Done", agent.run("Check Git status twice"));

        assertEquals(2, tool.invocations);
        List<ChatMessage> results = client.requests.getLast().messages().stream()
                .filter(message -> "tool".equals(message.role()) && "git_status".equals(message.toolName()))
                .toList();
        assertEquals(2, results.size());
        assertTrue(results.getLast().content().contains("git-1"));
        assertFalse(results.getLast().content().contains("working tree clean"));
    }

    @Test
    void shouldNeverDeduplicateMavenResults() throws IOException {
        ToolCall firstCall = call("maven-1", "maven", Map.of("goal", "test"));
        ToolCall secondCall = call("maven-2", "maven", Map.of("goal", "test"));
        RecordingChatClient client = new RecordingChatClient(
                toolResponse(firstCall), toolResponse(secondCall), finalResponse("Done")
        );
        CountingTool tool = new CountingTool("maven", ToolCapability.RUN_BUILD, "BUILD SUCCESS", "BUILD SUCCESS");
        Agent agent = new Agent(client, new ToolRegistry(List.of(tool)), MODEL, 5,
                ToolPolicy.forMode(RunMode.AGENT));

        assertEquals("Done", agent.run("Run Maven test twice"));

        assertEquals(2, tool.invocations);
        List<ChatMessage> results = client.requests.getLast().messages().stream()
                .filter(message -> "tool".equals(message.role()) && "maven".equals(message.toolName()))
                .toList();
        assertEquals(2, results.size());
        assertEquals("BUILD SUCCESS", results.getFirst().content());
        assertEquals("BUILD SUCCESS", results.getLast().content());
    }

    @Test
    void shouldNotDeduplicateWriteToolResults() throws IOException {
        ToolCall firstCall = call("write-1", "write_file", Map.of("path", "src/File.txt", "content", "same"));
        ToolCall secondCall = call("write-2", "write_file", Map.of("path", "src/File.txt", "content", "same"));
        RecordingChatClient client = new RecordingChatClient(
                toolResponse(firstCall), toolResponse(secondCall), finalResponse("Done")
        );
        CountingTool tool = new CountingTool("write_file", ToolCapability.WRITE_WORKSPACE, "written", "written");
        Agent agent = new Agent(client, new ToolRegistry(List.of(tool)), MODEL, 5,
                ToolPolicy.forMode(RunMode.AGENT));

        assertEquals("Done", agent.run("Write File.txt twice"));

        List<ChatMessage> results = client.requests.getLast().messages().stream()
                .filter(message -> "tool".equals(message.role()) && "write_file".equals(message.toolName()))
                .toList();
        assertEquals(2, results.size());
        assertEquals("written", results.getFirst().content());
        assertEquals("written", results.getLast().content());
    }

    private static ToolCall call(String id, String name, Map<String, Object> arguments) {
        return new ToolCall(id, new FunctionCall(0, name, arguments));
    }

    private static ChatResponse toolResponse(ToolCall call) {
        return new ChatResponse(MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(call)), true);
    }

    private static ChatResponse finalResponse(String message) {
        return new ChatResponse(MODEL, ChatMessage.assistant(message), true);
    }

    private static final class RecordingChatClient implements ChatClient {
        private final Queue<ChatResponse> responses = new ArrayDeque<>();
        private final List<ChatRequest> requests = new ArrayList<>();

        private RecordingChatClient(ChatResponse... responses) {
            this.responses.addAll(List.of(responses));
        }

        @Override
        public String model() {
            return MODEL;
        }

        @Override
        public ChatResponse chat(ChatRequest request) throws IOException {
            requests.add(new ChatRequest(request.model(), List.copyOf(request.messages()),
                    request.stream(), List.copyOf(request.tools())));
            ChatResponse response = responses.poll();
            if (response == null) {
                throw new IOException("Unexpected model request");
            }
            return response;
        }
    }

    private static final class CountingTool implements AgentTool {
        private final String name;
        private final ToolCapability capability;
        private final Queue<String> results = new ArrayDeque<>();
        private int invocations;

        private CountingTool(String name, ToolCapability capability, String... results) {
            this.name = name;
            this.capability = capability;
            this.results.addAll(List.of(results));
        }

        @Override
        public ToolCapability capability() {
            return capability;
        }

        @Override
        public ToolDefinition definition() {
            return new ToolDefinition("function", new FunctionDefinition(name, "Test tool",
                    Map.of("type", "object", "properties", Map.of())));
        }

        @Override
        public String execute(Map<String, Object> arguments) {
            invocations++;
            String result = results.poll();
            if (result == null) {
                throw new IllegalStateException("No test result configured for invocation " + invocations);
            }
            return result;
        }
    }
}
