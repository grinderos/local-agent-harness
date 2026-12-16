package harness.agent;

import harness.agent.budget.TaskBudget;
import harness.cancellation.CancellationToken;
import harness.cancellation.TaskCancelledException;
import harness.model.FunctionCall;
import harness.model.ToolCall;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;

class TaskBudgetCancellationTest {

    @Test
    void shouldSurfaceCancellationAtTheNextBudgetCheckpoint() {
        CancellationToken token = new CancellationToken();
        TaskBudget budget = new TaskBudget(Duration.ofMinutes(1), 5, 2, token);
        token.cancel("stop task");

        assertThrows(TaskCancelledException.class, () -> budget.checkTimeLimit("test phase"));
    }

    @Test
    void shouldNotReserveToolCallsAfterCancellation() {
        CancellationToken token = new CancellationToken();
        TaskBudget budget = new TaskBudget(Duration.ofMinutes(1), 5, 2, token);
        token.cancel("stop before dispatch");
        ToolCall call = new ToolCall("call-1", new FunctionCall(0, "read_file", Map.of("path", "A.java")));

        assertThrows(TaskCancelledException.class, () -> budget.reserveToolCalls(List.of(call), "dispatch"));
    }
}
