package harness;

import harness.agent.budget.TaskBudgetSettings;
import harness.agent.context.ContextManager;
import harness.api.ChatClientFactory;
import harness.api.ChatClientProvider;
import harness.application.approval.ApprovalHandler;
import harness.application.chat.ChatService;
import harness.application.event.ApplicationEventPublisher;
import harness.application.message.ApplicationMessageService;
import harness.application.session.SessionService;
import harness.application.task.AgentTaskServiceFactory;
import harness.application.task.PlanTaskService;
import harness.application.task.TaskManager;
import harness.application.task.WorkspaceResearchService;
import harness.config.AppConfig;
import harness.console.ConsoleApplication;
import harness.console.ConsoleInput;
import harness.console.approval.ConsoleApprovalHandler;
import harness.console.event.ConsoleEventPublisher;
import harness.execution.ProcessCommandExecutor;
import harness.persistence.session.JsonSessionRepository;
import harness.persistence.task.JsonTaskRepository;
import harness.tools.WorkspaceToolRegistryFactory;

import java.time.Duration;

/** Application bootstrap. Interactive behavior remains in the Console Frontend. */
public final class Main {

    private static final String SESSION_STORE_FILE = "sessions.json";
    private static final String TASK_STORE_FILE = "tasks.json";

    private Main() {
    }

    static void main() {
        AppConfig appConfig = AppConfig.load();
        ContextManager contextManager = new ContextManager(appConfig.maxRequestContextChars(), appConfig.maxToolResultChars());
        TaskBudgetSettings taskBudgetSettings = new TaskBudgetSettings(
                Duration.ofSeconds(appConfig.maxTaskDurationSeconds()),
                appConfig.maxTaskToolCalls(),
                appConfig.maxIdenticalToolCalls()
        );
        SessionService sessionService = new SessionService(
                new JsonSessionRepository(appConfig.dataDirectory().resolve(SESSION_STORE_FILE)), appConfig);
        ChatClientProvider chatClientProvider = new ChatClientFactory();

        try (ConsoleInput consoleInput = new ConsoleInput(System.in)) {
            ApprovalHandler approvalHandler = new ConsoleApprovalHandler(consoleInput, System.out);
            ConsoleEventPublisher eventPublisher = new ConsoleEventPublisher(System.out);
            ProcessCommandExecutor commandExecutor = new ProcessCommandExecutor();
            WorkspaceToolRegistryFactory toolRegistryFactory = new WorkspaceToolRegistryFactory(commandExecutor, approvalHandler);
            ChatService chatService = new ChatService(
                    sessionService,
                    chatClientProvider,
                    ApplicationEventPublisher.noOp(),
                    contextManager
            );
            WorkspaceResearchService researchService = new WorkspaceResearchService(
                    chatClientProvider,
                    toolRegistryFactory,
                    appConfig.maxAgentIterations(),
                    eventPublisher,
                    contextManager
            );
            PlanTaskService planTaskService = new PlanTaskService(chatClientProvider, researchService, contextManager);
            AgentTaskServiceFactory agentTaskServiceFactory = new AgentTaskServiceFactory(
                    chatClientProvider,
                    toolRegistryFactory,
                    appConfig.maxAgentIterations(),
                    eventPublisher,
                    contextManager
            );
            TaskManager taskManager = new TaskManager(
                    planTaskService,
                    agentTaskServiceFactory,
                    approvalHandler,
                    new JsonTaskRepository(appConfig.dataDirectory().resolve(TASK_STORE_FILE)),
                    eventPublisher,
                    taskBudgetSettings
            );
            ApplicationMessageService messageService = new ApplicationMessageService(
                    sessionService,
                    chatService,
                    taskManager
            );

            ConsoleApplication console = new ConsoleApplication(
                    consoleInput, System.out, sessionService, messageService);
            console.run();
        }
    }
}
