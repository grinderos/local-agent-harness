package harness.application.task;

import harness.agent.event.AgentExecutionEvent;
import harness.api.ChatClient;
import harness.api.ChatClientProvider;
import harness.application.approval.ApprovalHandler;
import harness.application.approval.ApprovalRequest;
import harness.application.approval.ApprovalType;
import harness.application.chat.ChatService;
import harness.application.event.ApplicationEvent;
import harness.application.event.TaskStateChangedEvent;
import harness.application.message.ApplicationMessageService;
import harness.application.session.ChatSession;
import harness.application.session.SessionService;
import harness.cancellation.CancellationToken;
import harness.config.AppConfig;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.console.ConsoleApplication;
import harness.console.approval.ConsoleApprovalHandler;
import harness.execution.CommandExecutor;
import harness.execution.ProcessCommandExecutor;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.model.FunctionCall;
import harness.model.ToolCall;
import harness.persistence.session.InMemorySessionRepository;
import harness.persistence.task.InMemoryTaskRepository;
import harness.tools.WorkspaceToolRegistryFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Scanner;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static harness.application.task.TaskExecutionReport.ChangeType;
import static harness.application.task.TaskExecutionReport.CompletionReason;
import static harness.application.task.TaskExecutionReport.Phase;
import static harness.application.task.TaskExecutionReport.ToolOutcome;
import static harness.application.task.TaskExecutionReport.ValidationStatus;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** End-to-end task workflows using real workspace/Git tools and scripted model responses. */
class TaskWorkflowIntegrationTest {

    private static final String MODEL = "task-workflow-integration-test";
    private static final String CONFIG_PATH = "src/main/resources/application.yml";
    private static final String CALCULATOR_PATH = "src/main/java/demo/Calculator.java";
    private static final String POM_PATH = "pom.xml";
    private static final String ORIGINAL_CONFIG = "app:\n  name: before\n";
    private static final String UPDATED_CONFIG = "app:\n  name: after\n";
    private static final String ORIGINAL_POM = "<project><maven.compiler.release>25</maven.compiler.release></project>\n";
    private static final Duration PROCESS_TIMEOUT = Duration.ofSeconds(30);

    @TempDir
    Path temporaryDirectory;

    private Path workspace;
    private ProcessCommandExecutor processExecutor;

    @BeforeEach
    void setUp() throws Exception {
        workspace = temporaryDirectory.resolve("workspace");
        Files.createDirectories(workspace.resolve("src/main/resources"));
        Files.createDirectories(workspace.resolve("src/main/java/demo"));
        Files.createDirectories(workspace.resolve("src/test/resources"));
        Files.writeString(workspace.resolve(CONFIG_PATH), ORIGINAL_CONFIG);
        Files.writeString(workspace.resolve(CALCULATOR_PATH),
                "package demo;\npublic class Calculator { public int add(int a, int b) { return a - b; } }\n");
        Files.writeString(workspace.resolve(POM_PATH), ORIGINAL_POM);
        processExecutor = new ProcessCommandExecutor();
        initializeGitRepository();
    }

    @Test
    void shouldCompleteApprovedTaskAndVerifyRealWorkspaceGitDiffAndMavenResult() throws Exception {
        ScriptedChatClient client = new ScriptedChatClient(
                fixed(researchToolCall()),
                fixed(finalResponse("Workspace research completed.")),
                fixed(planToolCall(List.of(CONFIG_PATH))),
                fixed(toolCalls(
                        toolRequest("write", "write_file", Map.of("path", CONFIG_PATH, "content", UPDATED_CONFIG)),
                        toolRequest("status", "git_status", Map.of()),
                        toolRequest("diff", "git_diff", Map.of()),
                        toolRequest("maven", "maven", Map.of("goal", "test"))
                )),
                fixed(finalResponse("Configuration updated and tests passed."))
        );
        List<ApprovalRequest> approvalRequests = new ArrayList<>();
        Fixture fixture = createFixture(client, request -> {
            approvalRequests.add(request);
            return true;
        });

        TaskSnapshot result = fixture.taskManager.executeAgentTask(fixture.session, "Update application name");

        assertEquals(TaskState.COMPLETED, result.state());
        assertEquals("Configuration updated and tests passed.", result.response());
        assertEquals(UPDATED_CONFIG, Files.readString(workspace.resolve(CONFIG_PATH)));

        TaskExecutionReport report = result.executionReport();
        assertEquals(CompletionReason.SUCCESS, report.completionReason());
        assertEquals(Phase.WORKSPACE_RESEARCH, report.toolExecutions().getFirst().phase());
        assertTrue(report.toolExecutions().stream().anyMatch(execution ->
                execution.phase() == Phase.AGENT_EXECUTION && execution.toolName().equals("git_status")
                        && execution.outcome() == ToolOutcome.SUCCEEDED));
        assertTrue(report.toolExecutions().stream().anyMatch(execution ->
                execution.phase() == Phase.AGENT_EXECUTION && execution.toolName().equals("git_diff")
                        && execution.outcome() == ToolOutcome.SUCCEEDED));
        assertEquals(1, report.fileChanges().size());
        assertEquals(ChangeType.UPDATED, report.fileChanges().getFirst().type());
        assertEquals(CONFIG_PATH, report.fileChanges().getFirst().path());
        assertEquals(1, report.validations().size());
        assertEquals(ValidationStatus.PASSED, report.validations().getFirst().status());
        assertEquals(0, report.validations().getFirst().exitCode());
        assertTrue(report.attentionItems().isEmpty());
        assertEquals(1, fixture.commandExecutor.mavenExecutions.get());
        ApprovalRequest planApproval = approvalRequests.stream()
                .filter(request -> request.type() == ApprovalType.EXECUTE_PLAN)
                .findFirst().orElseThrow();
        assertTrue(planApproval.details().get("plan")
                .contains("Files allowed to change:\n- " + CONFIG_PATH));

        String gitStatus = resultOf(fixture.agentEvents, "git_status");
        String gitDiff = resultOf(fixture.agentEvents, "git_diff");
        String maven = resultOf(fixture.agentEvents, "maven");
        assertTrue(gitStatus.contains(CONFIG_PATH), gitStatus);
        assertTrue(gitDiff.contains("-  name: before"), gitDiff);
        assertTrue(gitDiff.contains("+  name: after"), gitDiff);
        assertTrue(maven.contains("Status: BUILD SUCCESS"), maven);

        String independentGitDiff = runGit("diff", "--", CONFIG_PATH);
        assertTrue(independentGitDiff.contains("+  name: after"), independentGitDiff);
        assertEquals(List.of(TaskState.NEW, TaskState.RESEARCHING, TaskState.PLANNING,
                        TaskState.WAITING_APPROVAL, TaskState.RUNNING, TaskState.COMPLETED),
                taskStates(fixture.applicationEvents));
    }

    @Test
    void shouldFinishAsPlanRejectedWithoutStartingAgentOrChangingWorkspace() throws Exception {
        ScriptedChatClient client = new ScriptedChatClient(
                fixed(researchToolCall()),
                fixed(finalResponse("Workspace research completed.")),
                fixed(planToolCall(List.of(CONFIG_PATH)))
        );
        List<ApprovalType> approvalRequests = new ArrayList<>();
        Fixture fixture = createFixture(client, request -> {
            approvalRequests.add(request.type());
            return false;
        });

        TaskSnapshot result = fixture.taskManager.executeAgentTask(fixture.session, "Update application name");

        assertEquals(TaskState.PLAN_REJECTED, result.state());
        assertEquals(CompletionReason.PLAN_REJECTED, result.executionReport().completionReason());
        assertEquals(ORIGINAL_CONFIG, Files.readString(workspace.resolve(CONFIG_PATH)));
        assertEquals(List.of(ApprovalType.EXECUTE_PLAN), approvalRequests);
        assertEquals(3, client.requestCount.get(), "Research and planning should be the only model requests");
        assertTrue(result.executionReport().fileChanges().isEmpty());
        assertTrue(result.executionReport().validations().isEmpty());
        assertEquals(List.of(TaskState.NEW, TaskState.RESEARCHING, TaskState.PLANNING,
                        TaskState.WAITING_APPROVAL, TaskState.PLAN_REJECTED),
                taskStates(fixture.applicationEvents));
    }

    @Test
    void shouldReportPartialSuccessWhenOneToolFailsAfterAnotherChangedARealFile() throws Exception {
        String missingPath = "src/main/resources/missing.yml";
        ScriptedChatClient client = new ScriptedChatClient(
                fixed(researchToolCall()),
                fixed(finalResponse("Workspace research completed.")),
                fixed(planToolCall(List.of(CONFIG_PATH, missingPath))),
                fixed(toolCalls(
                        toolRequest("write-good", "write_file", Map.of("path", CONFIG_PATH, "content", UPDATED_CONFIG)),
                        toolRequest("write-bad", "write_file", Map.of("path", missingPath, "content", "not created"))
                )),
                fixed(finalResponse("The primary file was updated; one optional write failed."))
        );
        Fixture fixture = createFixture(client, request -> true);

        TaskSnapshot result = fixture.taskManager.executeAgentTask(fixture.session, "Update configuration");

        assertEquals(TaskState.COMPLETED, result.state());
        assertEquals(CompletionReason.PARTIAL_SUCCESS, result.executionReport().completionReason());
        assertEquals(UPDATED_CONFIG, Files.readString(workspace.resolve(CONFIG_PATH)));
        assertFalse(Files.exists(workspace.resolve(missingPath)));
        assertEquals(1, result.executionReport().fileChanges().size());
        assertEquals(CONFIG_PATH, result.executionReport().fileChanges().getFirst().path());
        assertTrue(result.executionReport().toolExecutions().stream()
                .anyMatch(execution -> execution.toolName().equals("write_file")
                        && execution.outcome() == ToolOutcome.FAILED));
        assertTrue(result.executionReport().attentionItems().stream()
                .anyMatch(item -> item.contains("write_file")));
    }

    @Test
    void shouldPersistFailedTaskReportWhenModelFailsAfterARealFileWasCreated() throws Exception {
        String createdPath = "src/test/resources/generated.properties";
        ScriptedChatClient client = new ScriptedChatClient(
                fixed(researchToolCall()),
                fixed(finalResponse("Workspace research completed.")),
                fixed(planToolCall(List.of(createdPath))),
                fixed(toolCall("create", "create_file", Map.of(
                        "path", createdPath, "content", "feature.enabled=true\n"))),
                failure(new IOException("Simulated model transport failure after file creation"))
        );
        Fixture fixture = createFixture(client, request -> true);

        IOException exception = assertThrows(IOException.class,
                () -> fixture.taskManager.executeAgentTask(fixture.session, "Create generated properties"));

        assertTrue(exception.getMessage().contains("transport failure"));
        TaskSnapshot failed = fixture.taskManager.getTasksForSession(fixture.session.id()).getFirst();
        assertEquals(TaskState.FAILED, failed.state());
        assertEquals(CompletionReason.FAILED, failed.executionReport().completionReason());
        assertNotNull(failed.failure());
        assertTrue(Files.exists(workspace.resolve(createdPath)));
        assertEquals("feature.enabled=true\n", Files.readString(workspace.resolve(createdPath)));
        assertEquals(1, failed.executionReport().fileChanges().size());
        assertEquals(ChangeType.CREATED, failed.executionReport().fileChanges().getFirst().type());
        assertEquals(createdPath, failed.executionReport().fileChanges().getFirst().path());
        assertTrue(failed.executionReport().attentionItems().stream()
                .anyMatch(item -> item.contains("Task failure") && item.contains("transport failure")));
        assertEquals(TaskState.FAILED, taskStates(fixture.applicationEvents).getLast());
    }

    @Test
    void shouldKeepCompletedFileChangesAndReportCancellationDuringNextModelRequest() throws Exception {
        String createdPath = "src/test/resources/cancelled-task.properties";
        CountDownLatch blockedModelRequest = new CountDownLatch(1);
        CountDownLatch cancellationReleasedRequest = new CountDownLatch(1);
        ScriptedChatClient client = new ScriptedChatClient(
                fixed(researchToolCall()),
                fixed(finalResponse("Workspace research completed.")),
                fixed(planToolCall(List.of(createdPath))),
                fixed(toolCall("create", "create_file", Map.of(
                        "path", createdPath, "content", "created.before.cancel=true\n"))),
                (request, token) -> {
                    blockedModelRequest.countDown();
                    try (CancellationToken.Registration ignored = token.onCancellation(
                            cancellationReleasedRequest::countDown)) {
                        if (!cancellationReleasedRequest.await(10, TimeUnit.SECONDS)) {
                            throw new IOException("Timed out waiting for cancellation signal");
                        }
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Blocking model request was interrupted", exception);
                    }
                    token.throwIfCancellationRequested();
                    return finalResponse("This response must not be reached after cancellation.");
                }
        );
        Fixture fixture = createFixture(client, request -> true);

        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            Future<TaskSnapshot> execution = worker.submit(() ->
                    fixture.taskManager.executeAgentTask(fixture.session, "Create a file then cancel"));
            assertTrue(blockedModelRequest.await(5, TimeUnit.SECONDS), "Agent did not reach the blocking model request");
            assertTrue(fixture.taskManager.isTaskRunning(fixture.session.id()));
            assertTrue(fixture.taskManager.cancelTask(fixture.session.id()));

            TaskSnapshot cancelled = execution.get(5, TimeUnit.SECONDS);
            assertEquals(TaskState.CANCELLED, cancelled.state());
            assertEquals(CompletionReason.CANCELLED, cancelled.executionReport().completionReason());
            assertTrue(Files.exists(workspace.resolve(createdPath)));
            assertEquals(1, cancelled.executionReport().fileChanges().size());
            assertEquals(ChangeType.CREATED, cancelled.executionReport().fileChanges().getFirst().type());
            assertEquals(createdPath, cancelled.executionReport().fileChanges().getFirst().path());
            assertFalse(fixture.taskManager.isTaskRunning(fixture.session.id()));
            assertEquals(TaskState.CANCELLED, taskStates(fixture.applicationEvents).getLast());
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw exception;
        } finally {
            worker.shutdownNow();
            worker.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void shouldReportMavenApprovalRejectionWithoutExecutingTheBuild() throws Exception {
        ScriptedChatClient client = new ScriptedChatClient(
                fixed(researchToolCall()),
                fixed(finalResponse("Workspace research completed.")),
                fixed(planToolCall(List.of(CONFIG_PATH))),
                fixed(toolCalls(
                        toolRequest("write", "write_file", Map.of("path", CONFIG_PATH, "content", UPDATED_CONFIG)),
                        toolRequest("maven", "maven", Map.of("goal", "test"))
                )),
                fixed(finalResponse("The file was updated; Maven was not run because approval was declined."))
        );
        List<ApprovalType> approvalRequests = new ArrayList<>();
        Fixture fixture = createFixture(client, request -> {
            approvalRequests.add(request.type());
            return request.type() != ApprovalType.RUN_MAVEN;
        });

        TaskSnapshot result = fixture.taskManager.executeAgentTask(fixture.session, "Update and test configuration");

        assertEquals(TaskState.COMPLETED, result.state());
        assertEquals(CompletionReason.PARTIAL_SUCCESS, result.executionReport().completionReason());
        assertEquals(List.of(ApprovalType.EXECUTE_PLAN, ApprovalType.RUN_MAVEN), approvalRequests);
        assertEquals(0, fixture.commandExecutor.mavenExecutions.get());
        assertEquals(UPDATED_CONFIG, Files.readString(workspace.resolve(CONFIG_PATH)));
        assertTrue(result.executionReport().toolExecutions().stream()
                .anyMatch(execution -> execution.toolName().equals("maven")
                        && execution.outcome() == ToolOutcome.APPROVAL_REJECTED));
        assertTrue(result.executionReport().validations().isEmpty(),
                "A rejected RUN is an approval decision, not an executed Maven validation attempt");
        assertTrue(result.executionReport().attentionItems().stream()
                .anyMatch(item -> item.contains("approval was declined")));
    }

    @Test
    void shouldRenderStructuredExecutionReportInConsoleWithoutDumpingRawToolData() throws Exception {
        String privateContent = "password=do-not-print-this";
        ScriptedChatClient client = new ScriptedChatClient(
                fixed(researchToolCall()),
                fixed(finalResponse("Workspace research completed.")),
                fixed(planToolCall(List.of(CONFIG_PATH))),
                fixed(toolCalls(
                        toolRequest("write", "write_file", Map.of("path", CONFIG_PATH, "content", privateContent)),
                        toolRequest("maven", "maven", Map.of("goal", "test"))
                )),
                fixed(finalResponse("Configuration updated."))
        );
        TestCommandExecutor commandExecutor = new TestCommandExecutor(
                processExecutor, new CommandExecutor.Result(0, "[INFO] BUILD SUCCESS", false, false));
        ChatClientProvider provider = settings -> client;
        AppConfig config = AppConfig.fromEnvironment(Map.of(), workspace);
        SessionService sessionService = new SessionService(new InMemorySessionRepository(), config);
        sessionService.createSession(RunMode.AGENT, workspace, ModelSettings.defaultsFor(ModelProvider.OLLAMA));
        String consoleInput = "/send\nUpdate application name\n/end\nAPPROVE\nRUN\n/exit\n";
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (Scanner scanner = new Scanner(new ByteArrayInputStream(consoleInput.getBytes(StandardCharsets.UTF_8)));
             PrintStream printStream = new PrintStream(output, true, StandardCharsets.UTF_8)) {
            ApprovalHandler approvals = new ConsoleApprovalHandler(scanner, printStream);
            WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(commandExecutor, approvals);
            ChatService chatService = new ChatService(sessionService, provider);
            WorkspaceResearchService researchService = new WorkspaceResearchService(provider, registryFactory, 10);
            PlanTaskService planTaskService = new PlanTaskService(provider, researchService);
            AgentTaskServiceFactory agentTaskServiceFactory = new AgentTaskServiceFactory(provider, registryFactory, 10);
            TaskManager taskManager = new TaskManager(
                    planTaskService, agentTaskServiceFactory, approvals, new InMemoryTaskRepository());
            ApplicationMessageService messageService = new ApplicationMessageService(
                    sessionService, chatService, taskManager);
            new ConsoleApplication(scanner, printStream, sessionService, messageService).run();
        }

        String rendered = output.toString(StandardCharsets.UTF_8);
        assertTrue(rendered.contains("Execution summary:"), rendered);
        assertTrue(rendered.contains("Outcome: SUCCESS"), rendered);
        assertTrue(rendered.contains("Changed files:"), rendered);
        assertTrue(rendered.contains("UPDATED " + CONFIG_PATH), rendered);
        assertTrue(rendered.contains("Validations:"), rendered);
        assertTrue(rendered.contains("maven goal=test - PASSED (exit code 0)"), rendered);
        assertFalse(rendered.contains(privateContent), "Console must not dump file content into the report");
        assertFalse(rendered.contains("password="), "Console must not expose raw tool arguments");
        assertEquals(1, commandExecutor.mavenExecutions.get());
    }

    @Test
    void shouldBlockBuildFileMutationAfterMavenReportsAnIncompatibleJdk() throws Exception {
        ScriptedChatClient client = new ScriptedChatClient(
                fixed(researchToolCall()),
                fixed(finalResponse("Calculator source and its test were located.")),
                fixed(planToolCall(List.of(CALCULATOR_PATH))),
                fixed(toolCall("maven-first", "maven", Map.of("goal", "test"))),
                fixed(toolCall("read-pom", "read_file", Map.of("path", POM_PATH))),
                fixed(toolCall("rewrite-pom", "apply_patch", Map.of(
                        "path", POM_PATH,
                        "old_text", "<maven.compiler.release>25</maven.compiler.release>",
                        "new_text", "<maven.compiler.release>21</maven.compiler.release>"))),
                fixed(finalResponse("The build environment does not support Java 25. I did not modify pom.xml."))
        );
        CommandExecutor.Result jdkFailure = new CommandExecutor.Result(
                1, "[ERROR] Fatal error compiling: error: release version 25 not supported", false, false);
        Fixture fixture = createFixture(client, request -> true, jdkFailure);

        TaskSnapshot result = fixture.taskManager.executeAgentTask(fixture.session,
                "Fix Calculator.add. Change only " + CALCULATOR_PATH + ". Do not modify pom.xml.");

        assertEquals(TaskState.COMPLETED, result.state());
        assertEquals(CompletionReason.PARTIAL_SUCCESS, result.executionReport().completionReason());
        assertEquals(ORIGINAL_POM, Files.readString(workspace.resolve(POM_PATH)));
        assertTrue(result.executionReport().validations().stream()
                .anyMatch(validation -> validation.status() == ValidationStatus.FAILED
                        && Integer.valueOf(1).equals(validation.exitCode())));
        assertTrue(result.executionReport().toolExecutions().stream()
                .anyMatch(execution -> execution.toolName().equals("apply_patch")
                        && execution.outcome() == ToolOutcome.FAILED
                        && execution.outcomeSummary().contains("outside the approved plan scope")));
        assertTrue(result.executionReport().fileChanges().isEmpty(),
                "An out-of-scope pom.xml attempt must not be reported as a file change");
        assertEquals(1, fixture.commandExecutor.mavenExecutions.get());
    }

    private Fixture createFixture(ScriptedChatClient client, ApprovalHandler approvalHandler) {
        return createFixture(client, approvalHandler,
                new CommandExecutor.Result(0,
                        "[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0\n[INFO] BUILD SUCCESS",
                        false, false));
    }

    private Fixture createFixture(
            ScriptedChatClient client,
            ApprovalHandler approvalHandler,
            CommandExecutor.Result mavenResult
    ) {
        TestCommandExecutor commandExecutor = new TestCommandExecutor(processExecutor, mavenResult);
        WorkspaceToolRegistryFactory registryFactory = new WorkspaceToolRegistryFactory(commandExecutor, approvalHandler);
        ChatClientProvider clientProvider = settings -> client;
        List<ApplicationEvent> applicationEvents = new ArrayList<>();
        List<AgentExecutionEvent> agentEvents = new ArrayList<>();

        WorkspaceResearchService researchService = new WorkspaceResearchService(
                clientProvider, registryFactory, 10, agentEvents::add);
        PlanTaskService planTaskService = new PlanTaskService(clientProvider, researchService);
        AgentTaskServiceFactory agentTaskServiceFactory = new AgentTaskServiceFactory(
                clientProvider, registryFactory, 10, agentEvents::add);
        InMemoryTaskRepository repository = new InMemoryTaskRepository();
        TaskManager taskManager = new TaskManager(
                planTaskService, agentTaskServiceFactory, approvalHandler, repository, applicationEvents::add);
        ChatSession session = ChatSession.create(
                RunMode.AGENT, workspace, ModelSettings.defaultsFor(ModelProvider.OLLAMA));
        return new Fixture(taskManager, session, commandExecutor, applicationEvents, agentEvents);
    }

    private void initializeGitRepository() throws IOException, InterruptedException {
        runGit("init");
        runGit("config", "--local", "user.name", "Harness Integration Tests");
        runGit("config", "--local", "user.email", "harness-integration-tests@example.invalid");
        runGit("add", "--", CONFIG_PATH, CALCULATOR_PATH, POM_PATH);
        runGit("commit", "--quiet", "-m", "Initial test workspace");
    }

    private String runGit(String... arguments) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("git");
        command.addAll(List.of(arguments));
        CommandExecutor.Result result = processExecutor.execute(command, workspace, PROCESS_TIMEOUT);
        assertFalse(result.timedOut(), result.output());
        assertEquals(0, result.exitCode(), result.output());
        return result.output();
    }

    private static List<TaskState> taskStates(List<ApplicationEvent> events) {
        return events.stream()
                .filter(TaskStateChangedEvent.class::isInstance)
                .map(TaskStateChangedEvent.class::cast)
                .map(TaskStateChangedEvent::newState)
                .toList();
    }

    private static String resultOf(List<AgentExecutionEvent> events, String toolName) {
        return events.stream()
                .filter(event -> event.type() == AgentExecutionEvent.Type.TOOL_COMPLETED
                        && toolName.equals(event.toolName()))
                .map(AgentExecutionEvent::result)
                .filter(Objects::nonNull)
                .reduce((first, second) -> second)
                .orElseThrow(() -> new AssertionError("No completed event for tool: " + toolName));
    }

    private static ChatStep fixed(ChatResponse response) {
        return (request, token) -> response;
    }

    private static ChatStep failure(IOException exception) {
        return (request, token) -> {
            throw exception;
        };
    }

    private static ChatResponse researchToolCall() {
        return toolCalls(toolRequest("research", "list_directory", Map.of("path", ".")));
    }

    private static ChatResponse planToolCall(List<String> allowedFiles) {
        return toolCalls(toolRequest("plan", "submit_plan", Map.of(
                "steps", List.of(Map.of("id", 1, "description", "Apply and verify the requested change")),
                "files_to_change", allowedFiles
        )));
    }

    private static ChatResponse toolCalls(ToolCall... calls) {
        return new ChatResponse(MODEL,
                new ChatMessage("assistant", null, null, null, null, List.of(calls)), true);
    }

    /** Creates a single ToolCall for composing multi-tool ChatResponses. */
    private static ToolCall toolRequest(String id, String name, Map<String, Object> arguments) {
        return new ToolCall(id, new FunctionCall(0, name, arguments));
    }

    /** Creates a ChatResponse containing exactly one tool call, for scripted model steps. */
    private static ChatResponse toolCall(String id, String name, Map<String, Object> arguments) {
        return toolCalls(toolRequest(id, name, arguments));
    }

    private static ChatResponse finalResponse(String content) {
        return new ChatResponse(MODEL, ChatMessage.assistant(content), true);
    }

    private interface ChatStep {
        ChatResponse respond(ChatRequest request, CancellationToken cancellationToken) throws IOException;
    }

    private static final class ScriptedChatClient implements ChatClient {
        private final Queue<ChatStep> steps = new ArrayDeque<>();
        private final AtomicInteger requestCount = new AtomicInteger();

        private ScriptedChatClient(ChatStep... steps) {
            this.steps.addAll(List.of(steps));
        }

        @Override
        public String model() {
            return MODEL;
        }

        @Override
        public ChatResponse chat(ChatRequest request) throws IOException {
            return next(request, CancellationToken.none());
        }

        @Override
        public ChatResponse chat(ChatRequest request, CancellationToken cancellationToken) throws IOException {
            cancellationToken.throwIfCancellationRequested();
            return next(request, cancellationToken);
        }

        private ChatResponse next(ChatRequest request, CancellationToken cancellationToken) throws IOException {
            requestCount.incrementAndGet();
            ChatStep step = steps.poll();
            if (step == null) {
                throw new IOException("No scripted response remains for the model request");
            }
            return step.respond(request, cancellationToken);
        }
    }

    private static final class TestCommandExecutor implements CommandExecutor {
        private final ProcessCommandExecutor delegate;
        private final CommandExecutor.Result mavenResult;
        private final AtomicInteger mavenExecutions = new AtomicInteger();

        private TestCommandExecutor(ProcessCommandExecutor delegate, CommandExecutor.Result mavenResult) {
            this.delegate = delegate;
            this.mavenResult = mavenResult;
        }

        @Override
        public Result execute(List<String> command, Path workingDirectory, Duration timeout)
                throws IOException, InterruptedException {
            return execute(command, workingDirectory, timeout, CancellationToken.none());
        }

        @Override
        public Result execute(List<String> command, Path workingDirectory, Duration timeout,
                              CancellationToken cancellationToken)
                throws IOException, InterruptedException {
            cancellationToken.throwIfCancellationRequested();
            if (isMaven(command)) {
                mavenExecutions.incrementAndGet();
                return mavenResult;
            }
            return delegate.execute(command, workingDirectory, timeout, cancellationToken);
        }

        private boolean isMaven(List<String> command) {
            return command.stream().anyMatch(argument ->
                    argument.equalsIgnoreCase("cmd.exe")
                            || argument.equalsIgnoreCase("mvn")
                            || argument.equalsIgnoreCase("mvn.cmd")
                            || argument.toLowerCase(java.util.Locale.ROOT).contains("mvn.cmd"));
        }
    }

    private record Fixture(
            TaskManager taskManager,
            ChatSession session,
            TestCommandExecutor commandExecutor,
            List<ApplicationEvent> applicationEvents,
            List<AgentExecutionEvent> agentEvents
    ) {
    }
}
