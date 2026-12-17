package harness.application.task;

import harness.api.ChatClient;
import harness.api.ChatClientProvider;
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
import harness.persistence.task.InMemoryTaskRepository;
import harness.tools.WorkspaceToolRegistryFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Queue;

import static harness.application.task.TaskExecutionReport.ChangeType;
import static harness.application.task.TaskExecutionReport.CompletionReason;
import static harness.application.task.TaskExecutionReport.Phase;
import static harness.application.task.TaskExecutionReport.ToolOutcome;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskManagerStructuredReportTest {

    private static final String MODEL = "structured-task-report-test";

    @TempDir
    Path workspace;

    @Test
    void shouldAttachPhaseAwareToolFactsFileChangesAndPartialFailuresToCompletedTask() throws IOException {
        FakeChatClient client = new FakeChatClient(
                toolCall("research-call", "list_directory", Map.of("path", ".")),
                finalResponse("Research found an empty test workspace."),
                planResponse(),
                toolCall("create-call", "create_file", Map.of("path", "created.txt", "content", "hello")),
                toolCall("failure-call", "missing_tool", Map.of()),
                finalResponse("The file was created. One optional tool was unavailable.")
        );
        ChatClientProvider provider = settings -> client;
        ApprovalHandler approvals = request -> true;
        CommandExecutor commandExecutor = (command, directory, timeout) ->
                new CommandExecutor.Result(0, "", false, false);
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(
                commandExecutor, approvals);
        WorkspaceResearchService researchService = new WorkspaceResearchService(provider, registryFactory, 5);
        PlanTaskService planTaskService = new PlanTaskService(provider, researchService);
        AgentTaskServiceFactory agentFactory = new AgentTaskServiceFactory(provider, registryFactory, 5);
        TaskManager manager = new TaskManager(
                planTaskService, agentFactory, approvals, new InMemoryTaskRepository());
        ChatSession session = ChatSession.create(
                RunMode.AGENT, workspace, ModelSettings.defaultsFor(ModelProvider.OLLAMA));

        TaskSnapshot result = manager.executeAgentTask(session, "Create a marker file in the workspace");

        assertEquals(TaskState.COMPLETED, result.state());
        assertEquals("The file was created. One optional tool was unavailable.", result.response());
        assertTrue(Files.exists(workspace.resolve("created.txt")));

        TaskExecutionReport report = result.executionReport();
        assertEquals(CompletionReason.PARTIAL_SUCCESS, report.completionReason());
        assertEquals(3, report.toolExecutions().size());
        assertEquals(Phase.WORKSPACE_RESEARCH, report.toolExecutions().getFirst().phase());
        assertEquals("list_directory", report.toolExecutions().getFirst().toolName());
        assertEquals(ToolOutcome.SUCCEEDED, report.toolExecutions().getFirst().outcome());
        assertEquals(Phase.AGENT_EXECUTION, report.toolExecutions().get(1).phase());
        assertEquals("create_file", report.toolExecutions().get(1).toolName());
        assertEquals(ToolOutcome.SUCCEEDED, report.toolExecutions().get(1).outcome());
        assertEquals("missing_tool", report.toolExecutions().get(2).toolName());
        assertEquals(ToolOutcome.FAILED, report.toolExecutions().get(2).outcome());
        assertEquals(1, report.fileChanges().size());
        assertEquals(ChangeType.CREATED, report.fileChanges().getFirst().type());
        assertEquals("created.txt", report.fileChanges().getFirst().path());
        assertTrue(report.attentionItems().stream().anyMatch(item -> item.contains("missing_tool")));
    }

    private static ChatResponse toolCall(String id, String name, Map<String, Object> arguments) {
        ToolCall call = new ToolCall(id, new FunctionCall(0, name, arguments));
        return new ChatResponse(MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(call)), true);
    }

    private static ChatResponse planResponse() {
        ToolCall call = new ToolCall("plan-call", new FunctionCall(0, "submit_plan", Map.of(
                "steps", List.of(Map.of("id", 1, "description", "Create the marker file")),
                "files_to_change", List.of("created.txt")
        )));
        return new ChatResponse(MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(call)), true);
    }

    private static ChatResponse finalResponse(String content) {
        return new ChatResponse(MODEL, ChatMessage.assistant(content), true);
    }

    private static final class FakeChatClient implements ChatClient {
        private final Queue<ChatResponse> responses = new ArrayDeque<>();

        private FakeChatClient(ChatResponse... responses) {
            this.responses.addAll(List.of(responses));
        }

        @Override
        public String model() {
            return MODEL;
        }

        @Override
        public ChatResponse chat(ChatRequest request) throws IOException {
            ChatResponse response = responses.poll();
            if (response == null) {
                throw new IOException("No fake model response configured");
            }
            return response;
        }
    }
}
