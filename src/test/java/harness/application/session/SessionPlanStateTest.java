package harness.application.session;

import harness.agent.planning.AgentPlan;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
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
        assertNull(state.activePlan());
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
        assertEquals(draft.plan(), approved.activePlan());
        assertTrue(approved.hasApprovedRevision());
        assertSame(approved, approved.approve(), "Approving an already approved plan must be idempotent");
    }

    @Test
    void shouldCreateANewDraftRevisionAndRetainTheOriginalRequestAndApprovedSnapshot() {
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
        assertEquals(approved.plan(), revised.activePlan());
        assertEquals(approved.revision(), revised.approvedRevision().revision());
    }

    @Test
    void shouldRestoreThePreviousApprovedRevisionWhenUpdatedDraftIsRejected() {
        SessionPlanState approved = SessionPlanState.draft(
                "Fix Calculator", plan("src/main/java/demo/Calculator.java"), RESEARCH, RESEARCH_TOOLS).approve();
        SessionPlanState revised = approved.reviseDraft(
                plan("src/main/java/demo/Calculator.java", "src/test/java/demo/CalculatorTest.java"),
                "Revised research summary.", List.of("read_file"));

        SessionPlanState restored = revised.rejectDraft();

        assertEquals(SessionPlanState.Status.APPROVED, restored.status());
        assertEquals(approved.originalRequest(), restored.originalRequest());
        assertEquals(approved.plan(), restored.plan());
        assertEquals(approved.revision(), restored.revision());
        assertEquals(approved.researchSummary(), restored.researchSummary());
        assertEquals(approved.scopeExtensions(), restored.scopeExtensions());
        assertTrue(restored.isApproved());
    }

    @Test
    void shouldKeepTheInitialDraftWhenThereIsNoPreviouslyApprovedRevision() {
        SessionPlanState draft = SessionPlanState.draft(
                "Initial objective", plan("src/main/java/demo/Calculator.java"), RESEARCH, RESEARCH_TOOLS);
        SessionPlanState newDraft = draft.newDraft(
                "New objective", plan("src/main/java/demo/NewFeature.java"), RESEARCH, RESEARCH_TOOLS);

        SessionPlanState afterRejection = newDraft.rejectDraft();

        assertSame(newDraft, afterRejection);
        assertEquals("New objective", afterRejection.originalRequest());
        assertFalse(afterRejection.isApproved());
    }

    @Test
    void shouldCreateNewObjectiveWhilePreservingPreviousApprovedRevisionUntilAcceptance() {
        SessionPlanState approved = SessionPlanState.draft(
                "Old objective", plan("src/main/java/demo/OldFeature.java"), RESEARCH, RESEARCH_TOOLS).approve();

        SessionPlanState proposal = approved.newDraft(
                "New objective", plan("src/main/java/demo/NewFeature.java"),
                "Research for the new objective.", List.of("list_directory"));

        assertEquals("New objective", proposal.originalRequest());
        assertEquals(approved.revision() + 1, proposal.revision());
        assertEquals(approved.plan(), proposal.activePlan());
        assertEquals("Old objective", proposal.activeOriginalRequest());
        assertEquals(SessionPlanState.Status.APPROVED, proposal.approve().status());
        assertEquals("New objective", proposal.approve().activeOriginalRequest());
        assertEquals(approved.plan(), proposal.rejectDraft().plan());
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
        assertEquals(extended.plan(), extended.activePlan());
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
