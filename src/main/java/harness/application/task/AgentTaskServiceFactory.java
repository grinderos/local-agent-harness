package harness.application.task;

import harness.agent.Agent;
import harness.agent.planning.TaskPlanner;
import harness.api.ChatClient;
import harness.api.ChatClientProvider;
import harness.application.approval.ApprovalHandler;
import harness.application.session.ChatSession;
import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.tools.ToolPolicy;
import harness.tools.ToolRegistry;
import harness.tools.WorkspaceToolRegistryFactory;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Creates a workspace- and model-specific AGENT workflow for the active session. */
public final class AgentTaskServiceFactory {

    private final ChatClientProvider chatClientProvider;
    private final WorkspaceToolRegistryFactory toolRegistryFactory;
    private final ApprovalHandler approvalHandler;
    private final int maxIterations;
    private final ConcurrentMap<ModelSettings, ChatClient> clients = new ConcurrentHashMap<>();

    public AgentTaskServiceFactory(
            ChatClientProvider chatClientProvider,
            WorkspaceToolRegistryFactory toolRegistryFactory,
            ApprovalHandler approvalHandler,
            int maxIterations
    ) {
        this.chatClientProvider = Objects.requireNonNull(chatClientProvider, "Chat client provider must not be null");
        this.toolRegistryFactory = Objects.requireNonNull(toolRegistryFactory, "Tool registry factory must not be null");
        this.approvalHandler = Objects.requireNonNull(approvalHandler, "Approval handler must not be null");
        if (maxIterations <= 0) {
            throw new IllegalArgumentException("Max iterations must be greater than zero");
        }
        this.maxIterations = maxIterations;
    }

    public AgentTaskResult executeTask(ChatSession session, String userTask) throws IOException {
        Objects.requireNonNull(session, "Session must not be null");
        if (session.mode() != RunMode.AGENT) {
            throw new IllegalArgumentException("AgentTaskServiceFactory requires an AGENT session");
        }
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
        ToolRegistry toolRegistry = toolRegistryFactory.create(session.workspace());
        Agent agent = new Agent(
                client,
                toolRegistry,
                client.model(),
                maxIterations,
                ToolPolicy.forMode(session.mode())
        );
        TaskPlanner planner = new TaskPlanner(client, client.model());

        return new AgentTaskService(planner, agent, approvalHandler).executeTask(userTask);
    }
}
