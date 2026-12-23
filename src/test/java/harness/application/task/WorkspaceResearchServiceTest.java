package harness.application.task;

import harness.api.ChatClient;
import harness.application.approval.ApprovalRequest;
import harness.application.approval.ApprovalType;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkspaceResearchServiceTest {

    private static final String MODEL = "research-test-model";

    @TempDir
    Path workspace;

    @Test
    void shouldResearchWorkspaceWithRestrictedToolsAndReturnExecutedEvidence() throws IOException {
        for (RunMode mode : List.of(RunMode.PLAN, RunMode.AGENT)) {
            FakeChatClient client = new FakeChatClient(
                    toolCallResponse("list_directory", Map.of("path", ".")),
                    finalResponse("The workspace contains a Maven project and a source tree.")
            );
            WorkspaceResearchService service = createService(client);

            WorkspaceResearchResult result = service.research(createSession(mode), "Add a health endpoint");

            assertTrue(result.summary().contains("Maven project"));
            assertEquals(List.of("list_directory"), result.executedToolNames());
            assertEquals(2, client.requests.size());

            List<String> suppliedTools = client.requests.getFirst().tools().stream()
                    .map(tool -> tool.function().name())
                    .toList();
            assertTrue(suppliedTools.containsAll(List.of(
                    "list_directory", "read_file", "search_files", "search_in_files", "git_status", "git_diff", "maven"
            )), "Maven must be available during research in " + mode);
            assertFalse(suppliedTools.contains("write_file"));
            assertFalse(suppliedTools.contains("delete_file"));
            String prompt = normalizeWhitespace(client.requests.getFirst().messages().getFirst().content());
            assertTrue(prompt.contains("Do not create, edit or delete workspace files"));
            assertTrue(prompt.contains("RUN_MAVEN"));
            assertTrue(prompt.contains("make that requested Maven operation the FIRST tool call"));
            assertTrue(prompt.contains("Only perform a whole-workspace/project scan when the user explicitly asks"));
            assertTrue(prompt.contains("Do not enumerate folders"));
            assertTrue(prompt.contains("pass the exact file path to search only that file"));
            assertTrue(prompt.contains("pass the narrowest relevant directory when searching across files"));
        }
    }

    @Test
    void shouldAcceptRequestedMavenVerificationWithoutUnrelatedFileReads() throws IOException {
        AtomicReference<ApprovalRequest> approvalRequest = new AtomicReference<>();
        AtomicInteger mavenRuns = new AtomicInteger();
        FakeChatClient client = new FakeChatClient(
                toolCallResponse("maven-call", "maven", Map.of("goal", "test")),
                finalResponse("Maven reported one failing test. No source files were needed for this verification-only request.")
        );
        CommandExecutor commandExecutor = (command, directory, timeout) -> {
            mavenRuns.incrementAndGet();
            return new CommandExecutor.Result(1,
                    "Tests run: 1, Failures: 1\nBUILD FAILURE", false, false);
        };
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(
                commandExecutor,
                request -> {
                    approvalRequest.set(request);
                    return true;
                }
        );
        WorkspaceResearchService service = new WorkspaceResearchService(settings -> client, registryFactory, 5);

        WorkspaceResearchResult result = service.research(
                createSession(RunMode.PLAN),
                "Run mvn test and report the result only. Do not inspect source files."
        );

        assertEquals(ApprovalType.RUN_MAVEN, approvalRequest.get().type());
        assertEquals(1, mavenRuns.get());
        assertEquals(List.of("maven"), result.executedToolNames());
        assertEquals(2, client.requests.size());
        assertTrue(result.summary().contains("failing test"));
    }

    @Test
    void shouldReadNamedFileDirectlyWithoutListingTheWorkspace() throws IOException {
        Path sourceFile = workspace.resolve("src/main/java/demo/Calculator.java");
        Files.createDirectories(sourceFile.getParent());
        Files.writeString(sourceFile, "package demo; class Calculator { int add(int a, int b) { return a + b; } }");

        FakeChatClient client = new FakeChatClient(
                toolCallResponse("read-call", "read_file", Map.of("path", "src/main/java/demo/Calculator.java")),
                finalResponse("Read only the explicitly named Calculator.java file.")
        );
        WorkspaceResearchService service = createService(client);

        WorkspaceResearchResult result = service.research(
                createSession(RunMode.AGENT),
                "Read src/main/java/demo/Calculator.java and explain its add method."
        );

        assertEquals(List.of("read_file"), result.executedToolNames());
        assertEquals(2, client.requests.size());
        assertTrue(result.summary().contains("Calculator.java"));
    }

    @Test
    void shouldRequireRunApprovalBeforeMavenResearchAndContinueWithWorkspaceReadsWhenRejected() throws IOException {
        AtomicReference<ApprovalRequest> approvalRequest = new AtomicReference<>();
        FakeChatClient client = new FakeChatClient(
                toolCallResponse("maven-call", "maven", Map.of("goal", "test")),
                toolCallResponse("directory-call", "list_directory", Map.of("path", ".")),
                finalResponse("Research completed after the optional Maven run was rejected.")
        );
        CommandExecutor commandExecutor = (command, directory, timeout) -> {
            throw new AssertionError("Maven must not execute when RUN approval is rejected");
        };
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(
                commandExecutor,
                request -> {
                    approvalRequest.set(request);
                    return false;
                }
        );
        WorkspaceResearchService service = new WorkspaceResearchService(settings -> client, registryFactory, 5);

        WorkspaceResearchResult result = service.research(createSession(RunMode.PLAN), "Inspect the build");

        assertEquals(ApprovalType.RUN_MAVEN, approvalRequest.get().type());
        assertTrue(approvalRequest.get().details().get("sideEffectsWarning").contains("modify files"));
        assertEquals(List.of("list_directory"), result.executedToolNames());
        assertEquals(3, client.requests.size());
        assertTrue(client.requests.getFirst().tools().stream()
                .anyMatch(tool -> "maven".equals(tool.function().name())));

        FakeChatClient mavenOnlyClient = new FakeChatClient(
                toolCallResponse("maven-only-call", "maven", Map.of("goal", "test")),
                finalResponse("The user rejected Maven, and no other workspace evidence was collected.")
        );
        WorkspaceResearchService mavenOnlyService = createService(mavenOnlyClient);
        IOException noEvidence = assertThrows(IOException.class,
                () -> mavenOnlyService.research(createSession(RunMode.PLAN), "Run Maven and report the result"));

        assertTrue(noEvidence.getMessage().contains("did not execute a successful relevant workspace evidence tool"));
        assertEquals(2, mavenOnlyClient.requests.size());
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

        assertTrue(exception.getMessage().contains("did not execute a successful relevant workspace evidence tool"));
        assertFalse(Files.exists(workspace.resolve("Injected.java")));
        assertEquals(2, client.requests.size());
    }

    @Test
    void shouldRejectResearchWhenModelDoesNotUseAnyWorkspaceEvidenceTool() {
        FakeChatClient client = new FakeChatClient(finalResponse("I think this is probably a Spring project."));
        WorkspaceResearchService service = createService(client);

        IOException exception = assertThrows(IOException.class,
                () -> service.research(createSession(RunMode.PLAN), "Add an endpoint"));

        assertTrue(exception.getMessage().contains("did not execute a successful relevant workspace evidence tool"));
        assertEquals(1, client.requests.size());
    }

    @Test
    void shouldNotAllowWorkspaceResearchInChatMode() {
        WorkspaceResearchService service = createService(new FakeChatClient());

        assertThrows(IllegalArgumentException.class,
                () -> service.research(createSession(RunMode.CHAT), "Explain the project"));
    }

    private static String normalizeWhitespace(String value) {
        return value.replaceAll("\\s+", " ").trim();
    }

    private WorkspaceResearchService createService(FakeChatClient client) {
        CommandExecutor unusedExecutor = (command, directory, timeout) -> {
            throw new AssertionError("No command is expected in this workspace research test");
        };
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(
                unusedExecutor, request -> false
        );
        return new WorkspaceResearchService(settings -> client, registryFactory, 5);
    }

    private ChatSession createSession(RunMode mode) {
        return ChatSession.create(mode, workspace, ModelSettings.defaultsFor(ModelProvider.OLLAMA));
    }

    private static ChatResponse toolCallResponse(String name, Map<String, Object> arguments) {
        return toolCallResponse("research-call", name, arguments);
    }

    private static ChatResponse toolCallResponse(String id, String name, Map<String, Object> arguments) {
        ToolCall call = new ToolCall(id, new FunctionCall(0, name, arguments));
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
