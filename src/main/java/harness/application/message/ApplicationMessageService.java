package harness.application.message;

import harness.application.chat.ChatService;
import harness.application.session.ChatSession;
import harness.application.session.SessionService;
import harness.application.task.TaskManager;
import harness.application.task.TaskSnapshot;
import harness.application.task.TaskState;
import harness.config.RunMode;
import harness.model.ChatMessage;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Routes session messages to CHAT, PLAN and AGENT application workflows. */
public final class ApplicationMessageService {

    private final SessionService sessionService;
    private final ChatService chatService;
    private final TaskManager taskManager;
    private final Set<UUID> activeSessions = ConcurrentHashMap.newKeySet();

    public ApplicationMessageService(SessionService sessionService, ChatService chatService, TaskManager taskManager) {
        this.sessionService = Objects.requireNonNull(sessionService, "Session service must not be null");
        this.chatService = Objects.requireNonNull(chatService, "Chat service must not be null");
        this.taskManager = Objects.requireNonNull(taskManager, "Task manager must not be null");
    }

    /** Requests cancellation of an active PLAN/AGENT operation for the session. */
    public boolean cancelTask(UUID sessionId) {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        return taskManager.cancelTask(sessionId);
    }

    public boolean isTaskRunning(UUID sessionId) {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        return taskManager.isTaskRunning(sessionId);
    }

    /** Returns immutable task snapshots, including structured reports for failed tasks. */
    public List<TaskSnapshot> getTasksForSession(UUID sessionId) {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        return taskManager.getTasksForSession(sessionId);
    }

    /** Sends one message through the workflow selected by the session's current mode. */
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
        var response = chatService.sendMessage(sessionId, content);
        return new SessionMessageResult(RunMode.CHAT, SessionMessageResult.Status.COMPLETED,
                response.content() == null ? "" : response.content());
    }

    private SessionMessageResult createPlan(ChatSession session, String content) throws IOException {
        sessionService.appendMessage(session.id(), ChatMessage.user(content));
        try {
            TaskSnapshot task = taskManager.createPlan(session, content);
            if (task.state() == TaskState.CANCELLED) {
                String response = "Task cancelled during workspace research or planning.";
                sessionService.appendMessage(session.id(), ChatMessage.assistant(response));
                return new SessionMessageResult(RunMode.PLAN, SessionMessageResult.Status.CANCELLED,
                        response, Optional.of(task.executionReport()));
            }
            String response = formatResearch(task) + "\n\nPlan:\n" + task.plan().toPromptText();
            sessionService.appendMessage(session.id(), ChatMessage.assistant(response));
            return new SessionMessageResult(RunMode.PLAN, SessionMessageResult.Status.COMPLETED,
                    response, Optional.of(task.executionReport()));
        } catch (IOException | RuntimeException exception) {
            appendFailureMessage(session.id(), exception);
            throw exception;
        }
    }

    private SessionMessageResult executeAgentTask(ChatSession session, String content) throws IOException {
        sessionService.appendMessage(session.id(), ChatMessage.user(content));
        TaskSnapshot task;
        try {
            task = taskManager.executeAgentTask(session, content);
        } catch (IOException | RuntimeException exception) {
            appendFailureMessage(session.id(), exception);
            throw exception;
        }

        String response;
        SessionMessageResult.Status status;
        if (task.state() == TaskState.PLAN_REJECTED) {
            status = SessionMessageResult.Status.PLAN_REJECTED;
            response = formatResearch(task)
                    + "\n\nProposed plan (rejected):\n" + task.plan().toPromptText()
                    + "\n\nAgent execution was not started.";
        } else if (task.state() == TaskState.CANCELLED) {
            status = SessionMessageResult.Status.CANCELLED;
            response = "Task cancelled.";
            if (task.researchSummary() != null) {
                response += "\n\n" + formatResearch(task);
            }
            if (task.plan() != null) {
                response += "\n\nApproved plan:\n" + task.plan().toPromptText();
            }
        } else {
            status = SessionMessageResult.Status.COMPLETED;
            response = formatResearch(task)
                    + "\n\nApproved plan:\n" + task.plan().toPromptText()
                    + "\n\nAgent response:\n" + (task.response() == null ? "" : task.response());
        }

        sessionService.appendMessage(session.id(), ChatMessage.assistant(response));
        return new SessionMessageResult(RunMode.AGENT, status, response, Optional.of(task.executionReport()));
    }

    private void appendFailureMessage(UUID sessionId, Exception exception) {
        String message = exception.getMessage();
        String reason = message == null || message.isBlank()
                ? exception.getClass().getSimpleName() : message;
        sessionService.appendMessage(sessionId, ChatMessage.assistant("Task failed: " + reason));
    }

    private String formatResearch(TaskSnapshot task) {
        return "Workspace research (tools: " + String.join(", ", task.researchToolNames()) + "):\n"
                + task.researchSummary();
    }
}
