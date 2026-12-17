package harness.application.message;

import harness.api.ChatClient;
import harness.api.ChatClientProvider;
import harness.application.approval.ApprovalHandler;
import harness.application.chat.ChatService;
import harness.application.session.ChatSession;
import harness.application.session.SessionService;
import harness.application.task.AgentTaskServiceFactory;
import harness.application.task.PlanTaskService;
import harness.application.task.TaskManager;
import harness.application.task.TaskSnapshot;
import harness.application.task.TaskState;
import harness.application.task.WorkspaceResearchService;
import harness.config.AppConfig;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.execution.CommandExecutor;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.persistence.session.InMemorySessionRepository;
import harness.persistence.task.InMemoryTaskRepository;
import harness.tools.WorkspaceToolRegistryFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static harness.application.task.TaskExecutionReport.CompletionReason;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApplicationMessageServiceReportTest {

    private static final String MODEL = "application-message-report-test";

    @TempDir
    Path workspace;

    @Test
    void shouldExposeStructuredReportForFailedTaskThroughApplicationLayer() {
        ChatClient client = new ChatClient() {
            @Override
            public String model() {
                return MODEL;
            }

            @Override
            public ChatResponse chat(ChatRequest request) {
                return new ChatResponse(MODEL, ChatMessage.assistant("I could not inspect the project."), true);
            }
        };
        ChatClientProvider provider = settings -> client;
        AppConfig config = AppConfig.fromEnvironment(Map.of(), workspace);
        SessionService sessions = new SessionService(new InMemorySessionRepository(), config);
        ChatSession session = sessions.createSession(
                RunMode.PLAN, workspace, ModelSettings.defaultsFor(ModelProvider.OLLAMA));
        ApprovalHandler approvals = ApprovalHandler.denyAll();
        CommandExecutor commandExecutor = (command, directory, timeout) ->
                new CommandExecutor.Result(0, "", false, false);
        WorkspaceToolRegistryFactory tools = new WorkspaceToolRegistryFactory(commandExecutor, approvals);
        WorkspaceResearchService research = new WorkspaceResearchService(provider, tools, 5);
        PlanTaskService planner = new PlanTaskService(provider, research);
        AgentTaskServiceFactory agentFactory = new AgentTaskServiceFactory(provider, tools, 5);
        TaskManager manager = new TaskManager(
                planner, agentFactory, approvals, new InMemoryTaskRepository());
        ApplicationMessageService service = new ApplicationMessageService(
                sessions, new ChatService(sessions, provider), manager);

        assertThrows(IOException.class, () -> service.sendMessage(session.id(), "Inspect this project"));

        List<TaskSnapshot> tasks = service.getTasksForSession(session.id());
        assertEquals(1, tasks.size());
        TaskSnapshot failedTask = tasks.getFirst();
        assertEquals(TaskState.FAILED, failedTask.state());
        assertEquals(CompletionReason.FAILED, failedTask.executionReport().completionReason());
        assertTrue(failedTask.executionReport().attentionItems().stream()
                .anyMatch(item -> item.contains("Workspace research did not execute")));
    }
}
