package harness.application.task;

import harness.api.ChatClient;
import harness.api.ChatClientProvider;
import harness.application.approval.ApprovalHandler;
import harness.application.event.ApplicationEvent;
import harness.application.event.TaskStateChangedEvent;
import harness.application.session.ChatSession;
import harness.cancellation.CancellationToken;
import harness.cancellation.TaskCancelledException;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskManagerCancellationTest {

    private static final String MODEL = "task-cancellation-test-model";

    @TempDir
    Path workspace;

    @Test
    void shouldCancelActivePlanDuringWorkspaceResearchAndPersistCancelledState() throws Exception {
        CountDownLatch secondModelRequestStarted = new CountDownLatch(1);
        CountDownLatch cancellationReleasedRequest = new CountDownLatch(1);
        AtomicInteger requestCount = new AtomicInteger();
        ChatClient client = new ChatClient() {
            @Override
            public String model() {
                return MODEL;
            }

            @Override
            public ChatResponse chat(ChatRequest request) throws IOException {
                throw new AssertionError("Task-managed requests must receive a cancellation token");
            }

            @Override
            public ChatResponse chat(ChatRequest request, CancellationToken token) throws IOException {
                if (requestCount.incrementAndGet() == 1) {
                    ToolCall call = new ToolCall("research-call",
                            new FunctionCall(0, "list_directory", Map.of("path", ".")));
                    return new ChatResponse(MODEL,
                            new ChatMessage("assistant", null, null, null, null, List.of(call)), true);
                }

                secondModelRequestStarted.countDown();
                try (CancellationToken.Registration ignored = token.onCancellation(
                        cancellationReleasedRequest::countDown)) {
                    try {
                        if (!cancellationReleasedRequest.await(5, TimeUnit.SECONDS)) {
                            throw new IOException("Test request timed out while waiting for cancellation");
                        }
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Test request was interrupted", exception);
                    }
                }
                throw new IOException("HTTP exchange closed while cancellation was requested");
            }
        };

        ChatClientProvider provider = settings -> client;
        CommandExecutor commandExecutor = (command, directory, timeout) ->
                new CommandExecutor.Result(0, "", false, false);
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(
                commandExecutor, ApprovalHandler.denyAll());
        WorkspaceResearchService researchService = new WorkspaceResearchService(provider, registryFactory, 5);
        PlanTaskService planTaskService = new PlanTaskService(provider, researchService);
        AgentTaskServiceFactory agentFactory = new AgentTaskServiceFactory(provider, registryFactory, 5);
        InMemoryTaskRepository repository = new InMemoryTaskRepository();
        List<ApplicationEvent> events = new ArrayList<>();
        TaskManager manager = new TaskManager(
                planTaskService, agentFactory, ApprovalHandler.denyAll(), repository, events::add);
        ChatSession session = ChatSession.create(
                RunMode.PLAN, workspace, ModelSettings.defaultsFor(ModelProvider.OLLAMA));

        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            Future<TaskSnapshot> execution = worker.submit(() -> manager.createPlan(session, "Inspect this workspace"));
            assertTrue(secondModelRequestStarted.await(5, TimeUnit.SECONDS));
            assertTrue(manager.isTaskRunning(session.id()));
            assertTrue(manager.cancelTask(session.id()));

            TaskSnapshot result = execution.get(5, TimeUnit.SECONDS);
            assertEquals(TaskState.CANCELLED, result.state());
            assertEquals(TaskState.CANCELLED,
                    repository.findBySessionId(session.id()).getFirst().state());
            assertFalse(manager.isTaskRunning(session.id()));
            assertTrue(events.stream()
                    .filter(TaskStateChangedEvent.class::isInstance)
                    .map(TaskStateChangedEvent.class::cast)
                    .anyMatch(event -> event.newState() == TaskState.CANCELLED));
            assertEquals(2, requestCount.get());
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof TaskCancelledException cancelled) {
                throw cancelled;
            }
            throw exception;
        } finally {
            worker.shutdownNow();
            worker.awaitTermination(5, TimeUnit.SECONDS);
        }
    }
}
