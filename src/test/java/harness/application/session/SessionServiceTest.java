package harness.application.session;

import harness.agent.planning.AgentPlan;
import harness.config.AppConfig;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.persistence.session.InMemorySessionRepository;
import harness.model.ChatMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SessionServiceTest {

    private SessionService sessionService;

    @BeforeEach
    void setUp() {
        AppConfig config = AppConfig.fromEnvironment(Map.of(), Path.of("default-workspace"));
        sessionService = new SessionService(new InMemorySessionRepository(), config);
    }

    @Test
    void shouldCreateSessionUsingApplicationDefaults() {
        ChatSession session = sessionService.createSession();

        assertEquals(RunMode.CHAT, session.mode());
        assertEquals(Path.of("default-workspace").toAbsolutePath().normalize(), session.workspace());
        assertEquals(ModelProvider.POLYSTRATA, session.modelSettings().provider());
    }

    @Test
    void shouldCreateSessionWithExplicitSettings() {
        ModelSettings settings = ModelSettings.defaultsFor(ModelProvider.OLLAMA);

        ChatSession session = sessionService.createSession(
                RunMode.PLAN,
                Path.of("another-workspace"),
                settings
        );

        assertEquals(RunMode.PLAN, session.mode());
        assertEquals(Path.of("another-workspace").toAbsolutePath().normalize(), session.workspace());
        assertEquals(settings, session.modelSettings());
    }

    @Test
    void shouldUpdateSessionAndKeepItsIdentity() {
        ChatSession created = sessionService.createSession();

        sessionService.renameSession(created.id(), "  Refactoring  ");
        sessionService.changeMode(created.id(), RunMode.AGENT);
        ChatSession updated = sessionService.appendMessage(
                created.id(),
                ChatMessage.user("Implement feature")
        );

        assertEquals(created.id(), updated.id());
        assertEquals("Refactoring", updated.title());
        assertEquals(RunMode.AGENT, updated.mode());
        assertEquals(1, updated.messages().size());
    }

    @Test
    void shouldPersistPlanDraftApprovalAndExplicitClearInTheSessionRepository() {
        ChatSession created = sessionService.createSession(RunMode.PLAN);
        SessionPlanState draft = SessionPlanState.draft(
                "Fix Calculator",
                new AgentPlan(List.of(new AgentPlan.Step(1, "Fix and test Calculator")),
                        List.of("src/main/java/demo/Calculator.java")),
                "Calculator implementation and tests were found.",
                List.of("read_file"));

        ChatSession withDraft = sessionService.savePlanState(created.id(), draft);
        ChatSession approved = sessionService.approveCurrentPlan(created.id());
        ChatSession cleared = sessionService.clearPlanState(created.id());

        assertEquals(draft, withDraft.planState());
        assertTrue(approved.planState().isApproved());
        assertEquals(draft.plan(), approved.planState().plan());
        assertNull(cleared.planState());
        assertNull(sessionService.getSession(created.id()).planState());
    }

    @Test
    void shouldRejectApprovalWhenSessionHasNoPlan() {
        ChatSession created = sessionService.createSession();

        assertThrows(IllegalStateException.class, () -> sessionService.approveCurrentPlan(created.id()));
    }

    @Test
    void shouldInvalidatePersistedPlanWhenWorkspaceChanges() {
        ChatSession created = sessionService.createSession(RunMode.AGENT)
                .withPlanState(SessionPlanState.draft(
                        "Fix Calculator",
                        new AgentPlan(List.of(new AgentPlan.Step(1, "Fix and test Calculator")),
                                List.of("src/main/java/demo/Calculator.java")),
                        "Calculator implementation and tests were found.",
                        List.of("read_file")));
        sessionService.savePlanState(created.id(), created.planState());

        ChatSession changed = sessionService.changeWorkspace(created.id(), Path.of("other-workspace"));

        assertNull(changed.planState());
        assertNull(sessionService.getSession(created.id()).planState());
    }

    @Test
    void shouldListAndDeleteSessions() {
        ChatSession first = sessionService.createSession();
        ChatSession second = sessionService.createSession(RunMode.PLAN);

        assertEquals(2, sessionService.getSessions().size());
        assertTrue(sessionService.deleteSession(first.id()));
        assertFalse(sessionService.deleteSession(first.id()));
        assertEquals(1, sessionService.getSessions().size());
        assertEquals(second.id(), sessionService.getSessions().getFirst().id());
    }

    @Test
    void shouldThrowWhenSessionDoesNotExist() {
        assertThrows(SessionNotFoundException.class, () -> sessionService.getSession(UUID.randomUUID()));
    }
}
