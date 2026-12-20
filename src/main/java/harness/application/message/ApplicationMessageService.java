package harness.application.message;

import harness.application.chat.ChatService;
import harness.application.session.ChatSession;
import harness.application.session.PlanCommand;
import harness.application.session.SessionPlanState;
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
import java.util.concurrent.ConcurrentMap;

/** Routes session messages to CHAT, PLAN and AGENT application workflows. */
public final class ApplicationMessageService {

    private final SessionService sessionService;
    private final ChatService chatService;
    private final TaskManager taskManager;
    private final Set<UUID> activeSessions = ConcurrentHashMap.newKeySet();
    private final ConcurrentMap<UUID, PlanCommand> queuedPlanCommands = new ConcurrentHashMap<>();
    private final Object planCommandLock = new Object();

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

    /**
     * Queues a one-shot plan command for the next non-empty message sent in this session.
     * Console/frontends call this use case instead of reaching into TaskManager.
     */
    public void queuePlanCommand(UUID sessionId, PlanCommand command) {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        Objects.requireNonNull(command, "Plan command must not be null");
        ChatSession session = sessionService.getSession(sessionId);
        if (session.mode() == RunMode.CHAT) {
            throw new IllegalStateException("Plan commands are available only in PLAN or AGENT mode");
        }
        if (command == PlanCommand.UPDATE && session.planState() == null) {
            throw new IllegalStateException("There is no session plan to update; use /plan new first");
        }

        synchronized (planCommandLock) {
            if (activeSessions.contains(sessionId)) {
                throw new IllegalStateException("A task is already running for this session");
            }
            PlanCommand previous = queuedPlanCommands.putIfAbsent(sessionId, command);
            if (previous != null) {
                throw new IllegalStateException("A plan command is already queued for the next message");
            }
        }
    }

    /** Clears a queued one-shot command, for example when the user changes session or mode. */
    public boolean clearQueuedPlanCommand(UUID sessionId) {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        synchronized (planCommandLock) {
            return queuedPlanCommands.remove(sessionId) != null;
        }
    }

    /** Sends one message through the workflow selected by the session's current mode. */
    public SessionMessageResult sendMessage(UUID sessionId, String content) throws IOException {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("User message must not be empty");
        }

        PlanCommand planCommand;
        synchronized (planCommandLock) {
            if (!activeSessions.add(sessionId)) {
                throw new IllegalStateException("A task is already running for this session");
            }
            planCommand = queuedPlanCommands.remove(sessionId);
        }

        try {
            ChatSession session = sessionService.getSession(sessionId);
            List<ChatMessage> sessionHistory = List.copyOf(session.messages());
            return switch (session.mode()) {
                case CHAT -> sendChat(sessionId, content);
                case PLAN -> createPlan(session, content, sessionHistory, planCommand);
                case AGENT -> executeAgentTask(session, content, sessionHistory, planCommand);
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

    private SessionMessageResult createPlan(
            ChatSession session,
            String content,
            List<ChatMessage> sessionHistory,
            PlanCommand command
    ) throws IOException {
        sessionService.appendMessage(session.id(), ChatMessage.user(content));
        try {
            TaskSnapshot task = taskManager.createPlan(session, content, sessionHistory, command);
            if (task.state() == TaskState.CANCELLED) {
                String response = "Task cancelled during workspace research or planning.";
                sessionService.appendMessage(session.id(), ChatMessage.assistant(response));
                return new SessionMessageResult(RunMode.PLAN, SessionMessageResult.Status.CANCELLED,
                        response, Optional.of(task.executionReport()));
            }

            // A research-only result is a completed user-facing answer, not an empty plan draft.
            if (task.plan() != null && !task.plan().requiresExecution()) {
                String response = researchOnlyAnswer(task);
                sessionService.appendMessage(session.id(), ChatMessage.assistant(response));
                return new SessionMessageResult(RunMode.PLAN, SessionMessageResult.Status.COMPLETED,
                        response, Optional.of(task.executionReport()));
            }

            SessionPlanState previous = session.planState();
            SessionPlanState nextState;
            if (previous == null) {
                nextState = SessionPlanState.draft(
                        content, task.plan(), task.researchSummary(), task.researchToolNames());
            } else if (command == PlanCommand.UPDATE) {
                nextState = previous.reviseDraft(
                        task.plan(), task.researchSummary(), task.researchToolNames());
            } else {
                // A normal PLAN message creates a new proposal; /plan new makes this explicit.
                nextState = previous.newDraft(
                        content, task.plan(), task.researchSummary(), task.researchToolNames());
            }
            sessionService.savePlanState(session.id(), nextState);

            String response = formatResearch(task) + "\n\nPlan (draft, revision "
                    + nextState.revision() + "):\n" + task.plan().toPromptText();
            if (nextState.approvedRevision() != null) {
                response += "\n\nThe previous approved plan remains active until this draft is approved.";
            }
            response += "\n\nSwitch to AGENT mode and send a task to approve and execute this plan.";
            sessionService.appendMessage(session.id(), ChatMessage.assistant(response));
            return new SessionMessageResult(RunMode.PLAN, SessionMessageResult.Status.COMPLETED,
                    response, Optional.of(task.executionReport()));
        } catch (IOException | RuntimeException exception) {
            appendFailureMessage(session.id(), exception);
            throw exception;
        }
    }

    private SessionMessageResult executeAgentTask(
            ChatSession session,
            String content,
            List<ChatMessage> sessionHistory,
            PlanCommand command
    ) throws IOException {
        sessionService.appendMessage(session.id(), ChatMessage.user(content));
        TaskSnapshot task;
        try {
            task = taskManager.executeAgentTask(
                    session, content, sessionHistory, command,
                    state -> sessionService.savePlanState(session.id(), state));
        } catch (IOException | RuntimeException exception) {
            appendFailureMessage(session.id(), exception);
            throw exception;
        }

        String response;
        SessionMessageResult.Status status;
        if (task.state() == TaskState.PLAN_REJECTED) {
            status = SessionMessageResult.Status.PLAN_REJECTED;
            ChatSession latest = sessionService.getSession(session.id());
            boolean previousPlanRemains = latest.planState() != null
                    && latest.planState().isApproved();
            response = formatResearch(task)
                    + "\n\nProposed plan (rejected):\n" + task.plan().toPromptText()
                    + (previousPlanRemains
                    ? "\n\nThe previous approved session plan remains active. Agent execution was not started."
                    : "\n\nAgent execution was not started. The draft remains available for approval or revision.");
        } else if (task.state() == TaskState.CANCELLED) {
            status = SessionMessageResult.Status.CANCELLED;
            response = "Task cancelled.";
            if (task.researchSummary() != null) {
                response += "\n\n" + formatResearch(task);
            }
            if (task.plan() != null) {
                response += "\n\nSession plan:\n" + task.plan().toPromptText();
            }
        } else if (task.plan() != null && !task.plan().requiresExecution()) {
            // No fake "approved plan" and no Execution section for an informational task.
            status = SessionMessageResult.Status.COMPLETED;
            response = researchOnlyAnswer(task);
        } else {
            status = SessionMessageResult.Status.COMPLETED;
            response = formatResearch(task)
                    + "\n\nApproved session plan:\n" + task.plan().toPromptText()
                    + "\n\nAgent response:\n" + (task.response() == null ? "" : task.response());
        }

        sessionService.appendMessage(session.id(), ChatMessage.assistant(response));
        return new SessionMessageResult(RunMode.AGENT, status, response, Optional.of(task.executionReport()));
    }

    private String researchOnlyAnswer(TaskSnapshot task) {
        String answer = task.response();
        if (answer == null || answer.isBlank()) {
            answer = task.researchSummary();
        }
        if (answer == null || answer.isBlank()) {
            answer = "Research completed, but no textual answer was produced.";
        }
        return answer;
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
