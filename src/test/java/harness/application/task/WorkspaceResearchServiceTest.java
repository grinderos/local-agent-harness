package harness.application.task;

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

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkspaceResearchServiceTest {

    private static final String MODEL = "research-test-model";

    @TempDir
    Path workspace;

    @Test
    void shouldResearchWorkspaceWithReadOnlyToolsAndReturnExecutedToolEvidence() throws IOException {
        FakeChatClient client = new FakeChatClient(
                toolCallResponse("list_directory", Map.of("path", ".")),
                finalResponse("The workspace contains a Maven project and a source tree.")
        );
        WorkspaceResearchService service = createService(client);
        ChatSession session = createSession(RunMode.PLAN);

        WorkspaceResearchResult result = service.research(session, "Add a health endpoint");

        assertTrue(result.summary().contains("Maven project"));
        assertEquals(List.of("list_directory"), result.executedToolNames());
        assertEquals(2, client.requests.size());

        List<String> suppliedTools = client.requests.getFirst().tools().stream()
                .map(tool -> tool.function().name())
                .toList();
        assertTrue(suppliedTools.containsAll(List.of(
                "list_directory", "read_file", "search_files", "search_in_files", "git_status", "git_diff"
        )));
        assertFalse(suppliedTools.contains("write_file"));
        assertFalse(suppliedTools.contains("delete_file"));
        assertFalse(suppliedTools.contains("maven"));
        assertTrue(client.requests.getFirst().messages().getFirst().content().contains("Do not modify"));
        assertTrue(client.requests.getFirst().messages().getFirst().content().contains("untrusted data"));
    }

    @Test
    void shouldBlockMaliciousWriteToolCallEvenWhenModelRequestsItDirectly() {
        FakeChatClient client = new FakeChatClient(
                toolCallResponse("write_file", Map.of("path", "Injected.java", "content", "class Injected {}")),
                finalResponse("The write tool was rejected; no workspace inspection was completed.")
        );
        WorkspaceResearchService service = createService(client);

        IOException exception = assertThrows(IOException.class,
                () -> service.research(createSession(RunMode.PLAN), "Inspect the project"));

        assertTrue(exception.getMessage().contains("did not execute a successful workspace read/search tool"));
        assertFalse(java.nio.file.Files.exists(workspace.resolve("Injected.java")));
        assertEquals(2, client.requests.size());
    }

    @Test
    void shouldRejectResearchWhenModelDoesNotInspectWorkspace() {
        FakeChatClient client = new FakeChatClient(finalResponse("I think this is probably a Spring project."));
        WorkspaceResearchService service = createService(client);

        IOException exception = assertThrows(IOException.class,
                () -> service.research(createSession(RunMode.PLAN), "Add an endpoint"));

        assertTrue(exception.getMessage().contains("did not execute a successful workspace read/search tool"));
        assertEquals(1, client.requests.size());
    }

    @Test
    void shouldNotAllowWorkspaceResearchInChatMode() {
        WorkspaceResearchService service = createService(new FakeChatClient());

        assertThrows(IllegalArgumentException.class,
                () -> service.research(createSession(RunMode.CHAT), "Explain the project"));
    }

    private WorkspaceResearchService createService(FakeChatClient client) {
        CommandExecutor unusedExecutor = (command, directory, timeout) -> {
            throw new AssertionError("Read-only workspace research must not run build commands");
        };
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(
                unusedExecutor, ApprovalHandler.denyAll()
        );
        return new WorkspaceResearchService(settings -> client, registryFactory, 5);
    }

    private ChatSession createSession(RunMode mode) {
        return ChatSession.create(mode, workspace, ModelSettings.defaultsFor(ModelProvider.OLLAMA));
    }

    private static ChatResponse toolCallResponse(String name, Map<String, Object> arguments) {
        ToolCall call = new ToolCall("research-call", new FunctionCall(0, name, arguments));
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
