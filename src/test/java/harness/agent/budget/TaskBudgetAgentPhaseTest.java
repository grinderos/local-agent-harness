package harness.agent.budget;

import harness.model.FunctionCall;
import harness.model.ToolCall;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TaskBudgetAgentPhaseTest {

    @Test
    void shouldResetIdenticalCallGuardBetweenAgentPhasesButKeepTotalBudget() throws Exception {
        TaskBudget budget = new TaskBudget(Duration.ofMinutes(1), 5, 2);
        Map<String, Object> arguments = Map.of("path", "src/main/java/demo/Summarizer.java");

        budget.reserveToolCalls(List.of(call("research-1", arguments)), "research");
        budget.reserveToolCalls(List.of(call("research-2", arguments)), "research");
        assertThrows(TaskBudgetExceededException.class,
                () -> budget.reserveToolCalls(List.of(call("research-3", arguments)), "research"));

        budget.beginAgentPhase();
        budget.reserveToolCalls(List.of(call("execution-1", arguments)), "execution");
        budget.reserveToolCalls(List.of(call("execution-2", arguments)), "execution");
        assertThrows(TaskBudgetExceededException.class,
                () -> budget.reserveToolCalls(List.of(call("execution-3", arguments)), "execution"));

        assertEquals(4, budget.toolCallsUsed(), "Phase reset must not replenish the task-wide call budget");
        assertEquals(1, budget.remainingToolCalls());
    }

    private static ToolCall call(String id, Map<String, Object> arguments) {
        return new ToolCall(id, new FunctionCall(0, "read_file", arguments));
    }
}
