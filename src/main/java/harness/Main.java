package harness;

import harness.api.ChatClientFactory;
import harness.api.ChatClientProvider;
import harness.application.approval.ApprovalHandler;
import harness.application.chat.ChatService;
import harness.application.message.ApplicationMessageService;
import harness.application.session.SessionService;
import harness.application.task.AgentTaskServiceFactory;
import harness.application.task.PlanTaskService;
import harness.config.AppConfig;
import harness.console.ConsoleApplication;
import harness.console.approval.ConsoleApprovalHandler;
import harness.execution.ProcessCommandExecutor;
import harness.persistence.session.InMemorySessionRepository;
import harness.tools.WorkspaceToolRegistryFactory;

import java.util.Scanner;

/** Application bootstrap. All interactive behavior lives in the Console Frontend. */
public final class Main {

    private Main() {
    }

    static void main() {
        AppConfig appConfig = AppConfig.load();
        SessionService sessionService = new SessionService(new InMemorySessionRepository(), appConfig);
        ChatClientProvider chatClientProvider = new ChatClientFactory();

        Scanner scanner = new Scanner(System.in);
        ApprovalHandler approvalHandler = new ConsoleApprovalHandler(scanner, System.out);

        ChatService chatService = new ChatService(sessionService, chatClientProvider);
        PlanTaskService planTaskService = new PlanTaskService(chatClientProvider);
        WorkspaceToolRegistryFactory toolRegistryFactory = new WorkspaceToolRegistryFactory(
                new ProcessCommandExecutor(), approvalHandler
        );
        AgentTaskServiceFactory agentTaskServiceFactory = new AgentTaskServiceFactory(
                chatClientProvider,
                toolRegistryFactory,
                approvalHandler,
                appConfig.maxAgentIterations()
        );
        ApplicationMessageService messageService = new ApplicationMessageService(
                sessionService,
                chatService,
                planTaskService,
                agentTaskServiceFactory
        );

        ConsoleApplication console = new ConsoleApplication(scanner, System.out, sessionService, messageService);
        console.run();
    }
}
