package harness.application.session;

import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.model.ChatMessage;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Immutable state of one conversation, including its current plan lifecycle state. */
public record ChatSession(
        UUID id,
        String title,
        RunMode mode,
        Path workspace,
        ModelSettings modelSettings,
        List<ChatMessage> messages,
        Instant createdAt,
        Instant updatedAt,
        SessionPlanState planState
) {

    /** Source-compatible constructor for callers that do not yet supply session plan state. */
    public ChatSession(
            UUID id,
            String title,
            RunMode mode,
            Path workspace,
            ModelSettings modelSettings,
            List<ChatMessage> messages,
            Instant createdAt,
            Instant updatedAt
    ) {
        this(id, title, mode, workspace, modelSettings, messages, createdAt, updatedAt, null);
    }

    public ChatSession {
        Objects.requireNonNull(id, "Session id must not be null");
        Objects.requireNonNull(mode, "Session mode must not be null");
        Objects.requireNonNull(workspace, "Workspace must not be null");
        Objects.requireNonNull(modelSettings, "Model settings must not be null");
        Objects.requireNonNull(messages, "Messages must not be null");
        Objects.requireNonNull(createdAt, "Created at must not be null");
        Objects.requireNonNull(updatedAt, "Updated at must not be null");

        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Session title must not be empty");
        }
        title = title.trim();
        workspace = workspace.toAbsolutePath().normalize();
        messages = List.copyOf(messages);

        if (updatedAt.isBefore(createdAt)) {
            throw new IllegalArgumentException("Updated at must not be before created at");
        }
    }

    public static ChatSession create(Path workspace, ModelSettings modelSettings) {
        return create(RunMode.CHAT, workspace, modelSettings);
    }

    public static ChatSession create(RunMode mode, Path workspace, ModelSettings modelSettings) {
        Instant now = Instant.now();
        return new ChatSession(
                UUID.randomUUID(),
                "New session",
                mode,
                workspace,
                modelSettings,
                List.of(),
                now,
                now,
                null
        );
    }

    public ChatSession appendMessage(ChatMessage message) {
        Objects.requireNonNull(message, "Message must not be null");
        var updatedMessages = new java.util.ArrayList<>(messages);
        updatedMessages.add(message);
        return copy(title, mode, workspace, modelSettings, updatedMessages, planState);
    }

    public ChatSession withTitle(String newTitle) {
        return copy(newTitle, mode, workspace, modelSettings, messages, planState);
    }

    public ChatSession withMode(RunMode newMode) {
        return copy(title, newMode, workspace, modelSettings, messages, planState);
    }

    /** A plan is workspace-specific; changing workspace invalidates it and all approved scope. */
    public ChatSession withWorkspace(Path newWorkspace) {
        Objects.requireNonNull(newWorkspace, "Workspace must not be null");
        Path normalized = newWorkspace.toAbsolutePath().normalize();
        SessionPlanState retainedPlan = workspace.equals(normalized) ? planState : null;
        return copy(title, mode, normalized, modelSettings, messages, retainedPlan);
    }

    public ChatSession withModelSettings(ModelSettings newModelSettings) {
        return copy(title, mode, workspace, newModelSettings, messages, planState);
    }

    public ChatSession withPlanState(SessionPlanState newPlanState) {
        return copy(title, mode, workspace, modelSettings, messages,
                Objects.requireNonNull(newPlanState, "Session plan state must not be null"));
    }

    public ChatSession withoutPlanState() {
        if (planState == null) {
            return this;
        }
        return copy(title, mode, workspace, modelSettings, messages, null);
    }

    /** Updates recency when the user explicitly activates this session. */
    public ChatSession markActive() {
        return copy(title, mode, workspace, modelSettings, messages, planState);
    }

    private ChatSession copy(
            String newTitle,
            RunMode newMode,
            Path newWorkspace,
            ModelSettings newModelSettings,
            List<ChatMessage> newMessages,
            SessionPlanState newPlanState
    ) {
        Instant now = Instant.now();
        if (now.isBefore(createdAt)) {
            now = createdAt;
        }
        if (now.isBefore(updatedAt)) {
            now = updatedAt;
        }

        return new ChatSession(
                id,
                newTitle,
                newMode,
                newWorkspace,
                newModelSettings,
                newMessages,
                createdAt,
                now,
                newPlanState
        );
    }
}
