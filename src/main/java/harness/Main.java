package harness;

import harness.agent.budget.TaskBudgetSettings;
import harness.agent.context.ContextManager;
import harness.api.ChatClientFactory;
import harness.api.ChatClientProvider;
import harness.application.approval.ApprovalHandler;
import harness.application.chat.ChatService;
import harness.application.event.ApplicationEventPublisher;
import harness.application.message.ApplicationMessageService;
import harness.application.session.SessionDeletionService;
import harness.application.session.SessionRepository;
import harness.application.session.SessionService;
import harness.application.task.AgentTaskServiceFactory;
import harness.application.task.PlanTaskService;
import harness.application.task.TaskManager;
import harness.application.task.TaskRecoveryService;
import harness.application.task.TaskRepository;
import harness.application.task.WorkspaceResearchService;
import harness.calibration.ContextCalibrationCommand;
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
import java.util.Objects;

/** Application bootstrap. Interactive behavior remains in the Console Frontend. */
public final class Main {

    private static final String SESSION_STORE_FILE = "sessions.json";
    private static final String TASK_STORE_FILE = "tasks.json";

    private Main() {
    }

    /** Kept as a no-argument entry point for the Java 25 launcher and existing direct callers. */
    static void main() {
        main(new String[0]);
    }

    /**
     * Supports standalone maintenance modes before normal application initialization.
     * The calibration branch never creates repositories, runs task recovery, or starts the REPL.
     */
    public static void main(String[] args) {
        Objects.requireNonNull(args, "Application arguments must not be null");
        if (args.length == 1 && ContextCalibrationCommand.FLAG.equals(args[0])) {
            try {
                new ContextCalibrationCommand().run();
                return;
            } catch (Exception exception) {
                if (exception instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                throw new IllegalStateException("Context calibration failed: " + exception.getMessage(), exception);
            }
        }
        if (args.length > 0) {
            throw new IllegalArgumentException("Unknown application arguments. Supported standalone flag: "
                    + ContextCalibrationCommand.FLAG);
        }
        runInteractiveApplication();
    }

    private static void runInteractiveApplication() {
        AppConfig appConfig = AppConfig.load();
        ContextManager contextManager = new ContextManager(appConfig.maxRequestContextChars(), appConfig.maxToolResultChars());
        TaskBudgetSettings taskBudgetSettings = new TaskBudgetSettings(
                Duration.ofSeconds(appConfig.maxTaskDurationSeconds()),
                appConfig.maxTaskToolCalls(),
                appConfig.maxIdenticalToolCalls()
        );

        SessionRepository sessionRepository = new JsonSessionRepository(
                appConfig.dataDirectory().resolve(SESSION_STORE_FILE));
        TaskRepository taskRepository = new JsonTaskRepository(
                appConfig.dataDirectory().resolve(TASK_STORE_FILE));

        TaskRecoveryService.RecoveryResult recoveryResult =
                new TaskRecoveryService(taskRepository, sessionRepository).recover();
        System.Logger logger = System.getLogger(Main.class.getName());
        if (recoveryResult.interruptedTaskCount() > 0) {
            logger.log(System.Logger.Level.WARNING,
                    "Marked {0} unfinished task(s) as INTERRUPTED after an application restart. "
                            + "No task was resumed automatically.",
                    recoveryResult.interruptedTaskCount());
        }
        if (recoveryResult.orphanedTaskCount() > 0) {
            logger.log(System.Logger.Level.WARNING,
                    "Found {0} task(s) referencing missing sessions. Their records were retained.",
                    recoveryResult.orphanedTaskCount());
        }

        SessionService sessionService = new SessionService(sessionRepository, appConfig);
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
                    taskRepository,
                    eventPublisher,
                    taskBudgetSettings
            );
            ApplicationMessageService messageService = new ApplicationMessageService(
                    sessionService,
                    chatService,
                    taskManager
            );
            SessionDeletionService sessionDeletionService = new SessionDeletionService(
                    sessionRepository, taskRepository, taskManager::isTaskRunning);

            ConsoleApplication console = new ConsoleApplication(
                    consoleInput, System.out, sessionService, messageService, sessionDeletionService);
            console.run();
        }
    }
}
