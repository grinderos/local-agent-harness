package harness.application.message;

import harness.agent.planning.AgentPlan;
import harness.application.chat.ChatService;
import harness.application.session.ChatSession;
import harness.application.session.SessionService;
import harness.application.task.AgentTaskResult;
import harness.application.task.AgentTaskServiceFactory;
import harness.application.task.PlanTaskService;
import harness.config.RunMode;
import harness.model.ChatMessage;

import java.io.IOException;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Routes a session message to the application workflow selected by its RunMode. */
public final class ApplicationMessageService {

    private final SessionService sessionService;
    private final ChatService chatService;
    private final PlanTaskService planTaskService;
    private final AgentTaskServiceFactory agentTaskServiceFactory;
    private final Set<UUID> activeSessions = ConcurrentHashMap.newKeySet();

    public ApplicationMessageService(
            SessionService sessionService,
            ChatService chatService,
            PlanTaskService planTaskService,
            AgentTaskServiceFactory agentTaskServiceFactory
    ) {
        this.sessionService = Objects.requireNonNull(sessionService, "Session service must not be null");
        this.chatService = Objects.requireNonNull(chatService, "Chat service must not be null");
        this.planTaskService = Objects.requireNonNull(planTaskService, "Plan task service must not be null");
        this.agentTaskServiceFactory = Objects.requireNonNull(
                agentTaskServiceFactory,
                "Agent task service factory must not be null"
        );
    }

    /** Sends one message through CHAT, PLAN, or AGENT workflow and stores non-CHAT results in the session. */
    public SessionMessageResult sendMessage(UUID sessionId, String content) throws IOException {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("User message must not be empty");
        }
        if (!activeSessions.add(sessionId)) {
            throw new IllegalStateException("A task is already running for this session");
        }

        try {
            ChatSession session = sessionService.getSession(sessionId);
            return switch (session.mode()) {
                case CHAT -> sendChat(sessionId, content);
                case PLAN -> createPlan(session, content);
                case AGENT -> executeAgentTask(session, content);
            };
        } finally {
            activeSessions.remove(sessionId);
        }
    }

    private SessionMessageResult sendChat(UUID sessionId, String content) throws IOException {
        ChatMessage response = chatService.sendMessage(sessionId, content);
        return new SessionMessageResult(RunMode.CHAT, SessionMessageResult.Status.COMPLETED,
                response.content() == null ? "" : response.content());
    }

    private SessionMessageResult createPlan(ChatSession session, String content) throws IOException {
        sessionService.appendMessage(session.id(), ChatMessage.user(content));
        AgentPlan plan = planTaskService.createPlan(session, content);
        String response = "Plan:\n" + plan.toPromptText()
                + "\n\nNote: this initial PLAN workflow does not inspect workspace files yet.";
        sessionService.appendMessage(session.id(), ChatMessage.assistant(response));
        return new SessionMessageResult(RunMode.PLAN, SessionMessageResult.Status.COMPLETED, response);
    }

    private SessionMessageResult executeAgentTask(ChatSession session, String content) throws IOException {
        sessionService.appendMessage(session.id(), ChatMessage.user(content));
        AgentTaskResult result = agentTaskServiceFactory.executeTask(session, content);

        String response;
        SessionMessageResult.Status status;
        if (result.status() == AgentTaskResult.Status.PLAN_REJECTED) {
            status = SessionMessageResult.Status.PLAN_REJECTED;
            response = "Plan was not approved. Agent execution was not started.\n\nProposed plan:\n"
                    + result.plan().toPromptText();
        } else {
            status = SessionMessageResult.Status.COMPLETED;
            response = "Approved plan:\n" + result.plan().toPromptText()
                    + "\n\nAgent response:\n" + result.response().orElse("The agent returned no final text response.");
        }

        sessionService.appendMessage(session.id(), ChatMessage.assistant(response));
        return new SessionMessageResult(RunMode.AGENT, status, response);
    }
}
