package harness.application.task;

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

/** Creates a read-only plan for a PLAN session. It does not execute project tools. */
public class PlanTaskService {

    private final ChatClientProvider chatClientProvider;
    private final ConcurrentMap<ModelSettings, ChatClient> clients = new ConcurrentHashMap<>();

    public PlanTaskService(ChatClientProvider chatClientProvider) {
        this.chatClientProvider = Objects.requireNonNull(chatClientProvider, "Chat client provider must not be null");
    }

    public AgentPlan createPlan(ChatSession session, String userTask) throws IOException {
        Objects.requireNonNull(session, "Session must not be null");
        if (session.mode() != RunMode.PLAN) {
            throw new IllegalArgumentException("PlanTaskService requires a PLAN session");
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
        return new TaskPlanner(client, client.model()).createPlan(userTask);
    }
}
