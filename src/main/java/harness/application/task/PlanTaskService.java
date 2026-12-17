package harness.application.task;

import harness.agent.budget.TaskBudget;
import harness.agent.event.AgentExecutionListener;
import harness.agent.context.ContextManager;
import harness.agent.planning.AgentPlan;
import harness.agent.planning.TaskPlanner;
import harness.api.ChatClient;
import harness.api.ChatClientProvider;
import harness.application.session.ChatSession;
import harness.config.ModelSettings;
import harness.config.RunMode;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Runs the read-only research and planning phases for PLAN and AGENT tasks. */
public final class PlanTaskService {

    private final ChatClientProvider chatClientProvider;
    private final WorkspaceResearchService workspaceResearchService;
    private final ContextManager contextManager;
    private final ConcurrentMap<ModelSettings, ChatClient> clients = new ConcurrentHashMap<>();

    public PlanTaskService(
            ChatClientProvider chatClientProvider,
            WorkspaceResearchService workspaceResearchService
    ) {
        this(chatClientProvider, workspaceResearchService, ContextManager.defaults());
    }

    public PlanTaskService(
            ChatClientProvider chatClientProvider,
            WorkspaceResearchService workspaceResearchService,
            ContextManager contextManager
    ) {
        this.chatClientProvider = Objects.requireNonNull(chatClientProvider, "Chat client provider must not be null");
        this.workspaceResearchService = Objects.requireNonNull(
                workspaceResearchService,
                "Workspace research service must not be null"
        );
        this.contextManager = Objects.requireNonNull(contextManager, "Context manager must not be null");
    }

    public WorkspaceResearchResult researchWorkspace(ChatSession session, String userTask) throws IOException {
        return researchWorkspace(session, userTask, TaskBudget.unlimited());
    }

    public WorkspaceResearchResult researchWorkspace(
            ChatSession session,
            String userTask,
            TaskBudget taskBudget
    ) throws IOException {
        return researchWorkspace(session, userTask, taskBudget, AgentExecutionListener.noOp());
    }

    /** Executes workspace research and forwards trace events to the task-scoped recorder. */
    public WorkspaceResearchResult researchWorkspace(
            ChatSession session,
            String userTask,
            TaskBudget taskBudget,
            AgentExecutionListener taskExecutionListener
    ) throws IOException {
        Objects.requireNonNull(taskBudget, "Task budget must not be null");
        Objects.requireNonNull(taskExecutionListener, "Task execution listener must not be null");
        taskBudget.checkTimeLimit("workspace research");
        WorkspaceResearchResult result = workspaceResearchService.research(
                session, userTask, taskBudget, taskExecutionListener);
        taskBudget.checkTimeLimit("workspace research result");
        return result;
    }

    public AgentPlan createPlan(ChatSession session, String userTask, WorkspaceResearchResult research) throws IOException {
        return createPlan(session, userTask, research, TaskBudget.unlimited());
    }

    public AgentPlan createPlan(
            ChatSession session,
            String userTask,
            WorkspaceResearchResult research,
            TaskBudget taskBudget
    ) throws IOException {
        Objects.requireNonNull(session, "Session must not be null");
        Objects.requireNonNull(taskBudget, "Task budget must not be null");
        if (session.mode() != RunMode.PLAN && session.mode() != RunMode.AGENT) {
            throw new IllegalArgumentException("Planning requires a PLAN or AGENT session");
        }
        Objects.requireNonNull(research, "Workspace research result must not be null");
        if (userTask == null || userTask.isBlank()) {
            throw new IllegalArgumentException("User task must not be empty");
        }

        ChatClient client = clients.computeIfAbsent(
                session.modelSettings(),
                settings -> Objects.requireNonNull(
                        chatClientProvider.getClient(settings),
                        "Chat client provider returned null"
                )
        );
        taskBudget.checkTimeLimit("plan creation");
        AgentPlan plan = new TaskPlanner(client, client.model(), contextManager, taskBudget)
                .createPlan(userTask, research.summary());
        taskBudget.checkTimeLimit("plan creation result");
        return plan;
    }
}
