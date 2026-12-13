package harness.application.session;

import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.model.ChatMessage;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Immutable state of one conversation. */
public record ChatSession(
        UUID id,
        String title,
        RunMode mode,
        Path workspace,
        ModelSettings modelSettings,
        List<ChatMessage> messages,
        Instant createdAt,
        Instant updatedAt
) {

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
                now
        );
    }

    public ChatSession appendMessage(ChatMessage message) {
        Objects.requireNonNull(message, "Message must not be null");
        var updatedMessages = new java.util.ArrayList<>(messages);
        updatedMessages.add(message);
        return copy(title, mode, workspace, modelSettings, updatedMessages);
    }

    public ChatSession withTitle(String newTitle) {
        return copy(newTitle, mode, workspace, modelSettings, messages);
    }

    public ChatSession withMode(RunMode newMode) {
        return copy(title, newMode, workspace, modelSettings, messages);
    }

    public ChatSession withWorkspace(Path newWorkspace) {
        return copy(title, mode, newWorkspace, modelSettings, messages);
    }

    public ChatSession withModelSettings(ModelSettings newModelSettings) {
        return copy(title, mode, workspace, newModelSettings, messages);
    }

    private ChatSession copy(
            String newTitle,
            RunMode newMode,
            Path newWorkspace,
            ModelSettings newModelSettings,
            List<ChatMessage> newMessages
    ) {
        Instant now = Instant.now();
        if (now.isBefore(createdAt)) {
            now = createdAt;
        }

        return new ChatSession(
                id,
                newTitle,
                newMode,
                newWorkspace,
                newModelSettings,
                newMessages,
                createdAt,
                now
        );
    }
}
