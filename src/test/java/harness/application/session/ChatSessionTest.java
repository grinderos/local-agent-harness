package harness.application.session;

import harness.agent.planning.AgentPlan;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.model.ChatMessage;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ChatSessionTest {

    private final ModelSettings modelSettings = ModelSettings.defaultsFor(ModelProvider.POLYSTRATA);

    @Test
    void shouldCreateChatSessionWithDefaultModeAndEmptyHistory() {
        ChatSession session = ChatSession.create(Path.of("workspace"), modelSettings);

        assertEquals(RunMode.CHAT, session.mode());
        assertEquals("New session", session.title());
        assertEquals(List.of(), session.messages());
        assertEquals(Path.of("workspace").toAbsolutePath().normalize(), session.workspace());
        assertNull(session.planState());
    }

    @Test
    void shouldReturnUpdatedCopyWhenAppendingMessageOrChangingSettings() {
        ChatSession original = ChatSession.create(Path.of("workspace"), modelSettings);

        ChatSession updated = original
                .appendMessage(ChatMessage.user("Hello"))
                .withMode(RunMode.PLAN)
                .withTitle("Project analysis");

        assertNotSame(original, updated);
        assertEquals(List.of(), original.messages());
        assertEquals(1, updated.messages().size());
        assertEquals(RunMode.CHAT, original.mode());
        assertEquals(RunMode.PLAN, updated.mode());
        assertEquals("Project analysis", updated.title());
        assertEquals(original.id(), updated.id());
    }

    @Test
    void shouldDefensivelyCopyMessageHistory() {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(ChatMessage.user("Initial"));

        java.time.Instant now = java.time.Instant.now();
        ChatSession session = new ChatSession(
                java.util.UUID.randomUUID(),
                "Test session",
                RunMode.CHAT,
                Path.of("workspace"),
                modelSettings,
                messages,
                now,
                now
        );
        messages.add(ChatMessage.user("Must not appear"));

        assertEquals(1, session.messages().size());
        assertThrows(UnsupportedOperationException.class,
                () -> session.messages().add(ChatMessage.user("Not allowed")));
    }

    @Test
    void shouldPreserveTheSessionPlanWhenChangingModeOrAppendingMessages() {
        SessionPlanState plan = draftPlan();
        ChatSession original = ChatSession.create(Path.of("workspace"), modelSettings)
                .withPlanState(plan);

        ChatSession updated = original
                .withMode(RunMode.AGENT)
                .appendMessage(ChatMessage.user("Continue the approved work"));

        assertEquals(plan, original.planState());
        assertEquals(plan, updated.planState());
        assertEquals(RunMode.AGENT, updated.mode());
    }

    @Test
    void shouldInvalidatePlanWhenWorkspaceChangesButKeepItForEquivalentPath() {
        SessionPlanState plan = draftPlan();
        ChatSession original = ChatSession.create(Path.of("workspace"), modelSettings)
                .withPlanState(plan);

        ChatSession sameWorkspace = original.withWorkspace(Path.of("workspace/../workspace"));
        ChatSession changedWorkspace = original.withWorkspace(Path.of("another-workspace"));

        assertEquals(plan, sameWorkspace.planState());
        assertNull(changedWorkspace.planState());
    }

    private static SessionPlanState draftPlan() {
        return SessionPlanState.draft(
                "Fix Calculator",
                new AgentPlan(List.of(new AgentPlan.Step(1, "Fix and test Calculator")),
                        List.of("src/main/java/demo/Calculator.java")),
                "Calculator implementation and tests were found.",
                List.of("read_file"));
    }
}
