package harness.application.session;

import harness.config.AppConfig;
import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.model.ChatMessage;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Application use cases for creating and managing chat sessions. */
public class SessionService {

    private final SessionRepository sessionRepository;
    private final AppConfig appConfig;

    public SessionService(SessionRepository sessionRepository, AppConfig appConfig) {
        this.sessionRepository = Objects.requireNonNull(sessionRepository, "Session repository must not be null");
        this.appConfig = Objects.requireNonNull(appConfig, "Application config must not be null");
    }

    /** Creates a CHAT session using the application's default workspace and model settings. */
    public ChatSession createSession() {
        return createSession(RunMode.CHAT);
    }

    /** Creates a session using the application's default workspace and model settings. */
    public ChatSession createSession(RunMode mode) {
        return createSession(mode, appConfig.defaultWorkspace(), appConfig.defaultModelSettings());
    }

    /** Creates a session with explicitly selected mode, workspace and model settings. */
    public ChatSession createSession(RunMode mode, Path workspace, ModelSettings modelSettings) {
        ChatSession session = ChatSession.create(mode, workspace, modelSettings);
        return sessionRepository.save(session);
    }

    public ChatSession getSession(UUID sessionId) {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        return sessionRepository.findById(sessionId)
                .orElseThrow(() -> new SessionNotFoundException(sessionId));
    }

    public List<ChatSession> getSessions() {
        return sessionRepository.findAll();
    }

    /** Persists an explicit session activation so it becomes the default after an application restart. */
    public ChatSession markActive(UUID sessionId) {
        return update(sessionId, ChatSession::markActive);
    }

    public ChatSession renameSession(UUID sessionId, String title) {
        return update(sessionId, session -> session.withTitle(title));
    }

    public ChatSession changeMode(UUID sessionId, RunMode mode) {
        return update(sessionId, session -> session.withMode(mode));
    }

    public ChatSession changeWorkspace(UUID sessionId, Path workspace) {
        return update(sessionId, session -> session.withWorkspace(workspace));
    }

    public ChatSession changeModelSettings(UUID sessionId, ModelSettings modelSettings) {
        return update(sessionId, session -> session.withModelSettings(modelSettings));
    }

    /** Appends a message to the latest stored session snapshot. */
    public ChatSession appendMessage(UUID sessionId, ChatMessage message) {
        return update(sessionId, session -> session.appendMessage(message));
    }

    /** Saves the current draft or approved plan as part of the owning session snapshot. */
    public ChatSession savePlanState(UUID sessionId, SessionPlanState planState) {
        Objects.requireNonNull(planState, "Session plan state must not be null");
        return update(sessionId, session -> session.withPlanState(planState));
    }

    /** Marks the current plan revision as approved without changing its file scope or revision. */
    public ChatSession approveCurrentPlan(UUID sessionId) {
        return update(sessionId, session -> {
            SessionPlanState current = session.planState();
            if (current == null) {
                throw new IllegalStateException("The session does not have a plan to approve");
            }
            return session.withPlanState(current.approve());
        });
    }

    /** Clears the active plan and any approved file-scope extensions. */
    public ChatSession clearPlanState(UUID sessionId) {
        return update(sessionId, ChatSession::withoutPlanState);
    }

    /** Deletes a session record. Production UI should use SessionDeletionService to also remove task history. */
    public boolean deleteSession(UUID sessionId) {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        return sessionRepository.deleteById(sessionId);
    }

    private ChatSession update(UUID sessionId, SessionUpdate update) {
        ChatSession current = getSession(sessionId);
        ChatSession updated = update.apply(current);
        return sessionRepository.save(updated);
    }

    @FunctionalInterface
    private interface SessionUpdate {
        ChatSession apply(ChatSession session);
    }
}
