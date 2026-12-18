package harness.application.session;

import harness.agent.planning.AgentPlan;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SessionPlanStateTest {

    private static final String RESEARCH = "Observed a Maven project with Calculator and its tests.";
    private static final List<String> RESEARCH_TOOLS = List.of("list_directory", "read_file");

    @Test
    void shouldCreateAnUnapprovedFirstRevision() {
        SessionPlanState state = SessionPlanState.draft(
                "Fix Calculator", plan("src/main/java/demo/Calculator.java"), RESEARCH, RESEARCH_TOOLS);

        assertEquals("Fix Calculator", state.originalRequest());
        assertEquals(SessionPlanState.Status.DRAFT, state.status());
        assertEquals(1, state.revision());
        assertFalse(state.isApproved());
        assertEquals(List.of("src/main/java/demo/Calculator.java"), state.plan().allowedFileChanges());
        assertEquals(RESEARCH_TOOLS, state.researchToolNames());
    }

    @Test
    void shouldApproveTheCurrentRevisionWithoutChangingItsScope() {
        SessionPlanState draft = SessionPlanState.draft(
                "Fix Calculator", plan("src/main/java/demo/Calculator.java"), RESEARCH, RESEARCH_TOOLS);

        SessionPlanState approved = draft.approve();

        assertNotSame(draft, approved);
        assertTrue(approved.isApproved());
        assertEquals(draft.revision(), approved.revision());
        assertEquals(draft.plan(), approved.plan());
        assertEquals(draft.originalRequest(), approved.originalRequest());
        assertTrue(approved.approve() == approved, "Approving an already approved plan must be idempotent");
    }

    @Test
    void shouldCreateANewDraftRevisionAndRetainTheOriginalRequest() {
        SessionPlanState approved = SessionPlanState.draft(
                "Fix Calculator", plan("src/main/java/demo/Calculator.java"), RESEARCH, RESEARCH_TOOLS).approve();

        SessionPlanState revised = approved.reviseDraft(
                plan("src/main/java/demo/Calculator.java", "src/test/java/demo/CalculatorTest.java"),
                "Tests reveal a required update to CalculatorTest.",
                List.of("read_file", "search_in_files"));

        assertEquals("Fix Calculator", revised.originalRequest());
        assertEquals(2, revised.revision());
        assertEquals(SessionPlanState.Status.DRAFT, revised.status());
        assertFalse(revised.isApproved());
        assertEquals(2, revised.plan().allowedFileChanges().size());
        assertTrue(revised.scopeExtensions().isEmpty());
    }

    @Test
    void shouldRecordAnApprovedScopeExtensionAndAddItsPathsToThePlan() {
        SessionPlanState approved = SessionPlanState.draft(
                "Fix Calculator", plan("src/main/java/demo/Calculator.java"), RESEARCH, RESEARCH_TOOLS).approve();

        SessionPlanState extended = approved.withApprovedScopeExtension(
                List.of("src/test/java/demo/CalculatorTest.java"),
                "The changed method contract requires updating its unit test.");

        assertEquals(2, extended.plan().allowedFileChanges().size());
        assertEquals(1, extended.scopeExtensions().size());
        assertEquals(List.of("src/test/java/demo/CalculatorTest.java"),
                extended.scopeExtensions().getFirst().paths());
        assertEquals("The changed method contract requires updating its unit test.",
                extended.scopeExtensions().getFirst().reason());
        assertTrue(extended.isApproved());
        assertEquals(approved.revision(), extended.revision());
    }

    @Test
    void shouldRejectScopeExtensionForDraftPlanOrAlreadyAllowedPath() {
        SessionPlanState draft = SessionPlanState.draft(
                "Fix Calculator", plan("src/main/java/demo/Calculator.java"), RESEARCH, RESEARCH_TOOLS);
        SessionPlanState approved = draft.approve();

        assertThrows(IllegalStateException.class, () -> draft.withApprovedScopeExtension(
                List.of("src/test/java/demo/CalculatorTest.java"), "Need the test file."));
        assertThrows(IllegalArgumentException.class, () -> approved.withApprovedScopeExtension(
                List.of("src/main/java/demo/Calculator.java"), "Already authorized."));
    }

    private static AgentPlan plan(String... paths) {
        return new AgentPlan(List.of(new AgentPlan.Step(1, "Implement and verify the requested change")),
                List.of(paths));
    }
}
