package harness.agent.budget;

import harness.application.approval.ApprovalHandler;
import harness.application.approval.TaskBudgetApprovalHandler;
import harness.model.FunctionCall;
import harness.model.ToolCall;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskBudgetTest {

    @Test
    void shouldCountCallsWithinTotalBudget() throws Exception {
        TaskBudget budget = new TaskBudget(Duration.ofSeconds(30), 2, 2);

        budget.reserveToolCalls(List.of(call("1", "read_file", Map.of("path", "A.java"))), "test");
        budget.reserveToolCalls(List.of(call("2", "read_file", Map.of("path", "B.java"))), "test");

        assertEquals(2, budget.toolCallsUsed());
        assertEquals(0, budget.remainingToolCalls());
    }

    @Test
    void shouldRejectWholeBatchWhenTotalBudgetWouldBeExceeded() throws Exception {
        TaskBudget budget = new TaskBudget(Duration.ofSeconds(30), 2, 2);
        budget.reserveToolCalls(List.of(call("1", "read_file", Map.of("path", "A.java"))), "test");

        TaskBudgetExceededException exception = assertThrows(
                TaskBudgetExceededException.class,
                () -> budget.reserveToolCalls(List.of(
                        call("2", "read_file", Map.of("path", "B.java")),
                        call("3", "read_file", Map.of("path", "C.java"))
                ), "test")
        );

        assertTrue(exception.getMessage().contains("requested 2"));
        assertEquals(1, budget.toolCallsUsed(), "A rejected batch must not partially consume the budget");
    }

    @Test
    void shouldBlockToolCallAfterConfiguredNumberOfIdenticalOccurrences() throws Exception {
        TaskBudget budget = new TaskBudget(Duration.ofSeconds(30), 10, 2);
        Map<String, Object> arguments = Map.of("path", "src/Main.java");

        budget.reserveToolCalls(List.of(call("1", "read_file", arguments)), "test");
        budget.reserveToolCalls(List.of(call("2", "read_file", arguments)), "test");

        TaskBudgetExceededException exception = assertThrows(
                TaskBudgetExceededException.class,
                () -> budget.reserveToolCalls(List.of(call("3", "read_file", arguments)), "test")
        );

        assertTrue(exception.getMessage().contains("Repeated identical tool-call"));
        assertTrue(exception.getMessage().contains("read_file"));
        assertEquals(2, budget.toolCallsUsed());
    }

    @Test
    void shouldTreatArgumentMapsWithDifferentKeyOrderAsIdentical() throws Exception {
        TaskBudget budget = new TaskBudget(Duration.ofSeconds(30), 10, 1);
        Map<String, Object> first = new LinkedHashMap<>();
        first.put("path", "src/Main.java");
        first.put("options", Map.of("encoding", "UTF-8", "strict", true));
        Map<String, Object> second = new LinkedHashMap<>();
        second.put("options", Map.of("strict", true, "encoding", "UTF-8"));
        second.put("path", "src/Main.java");

        budget.reserveToolCalls(List.of(call("1", "read_file", first)), "test");

        assertThrows(
                TaskBudgetExceededException.class,
                () -> budget.reserveToolCalls(List.of(call("2", "read_file", second)), "test")
        );
    }

    @Test
    void shouldAllowSameToolWithDifferentArguments() throws Exception {
        TaskBudget budget = new TaskBudget(Duration.ofSeconds(30), 10, 1);

        budget.reserveToolCalls(List.of(call("1", "read_file", Map.of("path", "A.java"))), "test");
        budget.reserveToolCalls(List.of(call("2", "read_file", Map.of("path", "B.java"))), "test");

        assertEquals(2, budget.toolCallsUsed());
    }

    @Test
    void shouldExcludePausedApprovalTimeFromDeadline() throws Exception {
        AtomicLong clock = new AtomicLong();
        TaskBudget budget = new TaskBudget(Duration.ofNanos(10), 5, 2, clock::get);

        clock.set(8);
        budget.pause();
        clock.set(1_008);
        budget.resume();
        clock.set(1_009);

        budget.checkTimeLimit("after approval");
        assertEquals(Duration.ofNanos(9), budget.elapsedActiveTime());

        clock.set(1_010);
        assertThrows(TaskBudgetExceededException.class, () -> budget.checkTimeLimit("after approval"));
    }

    @Test
    void shouldRejectWorkAfterDeadline() {
        AtomicLong clock = new AtomicLong();
        TaskBudget budget = new TaskBudget(Duration.ofNanos(10), 5, 2, clock::get);
        clock.set(10);

        TaskBudgetExceededException exception = assertThrows(
                TaskBudgetExceededException.class,
                () -> budget.checkTimeLimit("planning")
        );

        assertTrue(exception.getMessage().contains("planning"));
        assertTrue(exception.getMessage().contains("time budget"));
    }

    @Test
    void shouldNotExposeToolArgumentsInLoopDetectionError() throws Exception {
        TaskBudget budget = new TaskBudget(Duration.ofSeconds(30), 10, 1);
        Map<String, Object> arguments = Map.of("token", "do-not-print-this-secret");
        budget.reserveToolCalls(List.of(call("1", "read_file", arguments)), "test");

        TaskBudgetExceededException exception = assertThrows(
                TaskBudgetExceededException.class,
                () -> budget.reserveToolCalls(List.of(call("2", "read_file", arguments)), "test")
        );

        assertFalse(exception.getMessage().contains("do-not-print-this-secret"));
    }


    @Test
    void shouldExcludeAllApprovalWaitTimeFromTaskDeadline() throws Exception {
        AtomicLong clock = new AtomicLong();
        TaskBudget budget = new TaskBudget(Duration.ofNanos(10), 5, 2, clock::get);
        ApprovalHandler delegate = request -> {
            clock.set(1_000);
            return true;
        };
        TaskBudgetApprovalHandler approvalHandler = new TaskBudgetApprovalHandler(delegate, budget);

        assertTrue(approvalHandler.requestApproval(null));

        budget.checkTimeLimit("after approval");
        assertEquals(Duration.ZERO, budget.elapsedActiveTime());
    }

    @Test
    void shouldResumeTaskClockWhenApprovalHandlerThrows() {
        AtomicLong clock = new AtomicLong();
        TaskBudget budget = new TaskBudget(Duration.ofNanos(10), 5, 2, clock::get);
        ApprovalHandler delegate = request -> {
            clock.set(1_000);
            throw new IllegalStateException("Approval UI failed");
        };
        TaskBudgetApprovalHandler approvalHandler = new TaskBudgetApprovalHandler(delegate, budget);

        assertThrows(IllegalStateException.class, () -> approvalHandler.requestApproval(null));

        clock.set(1_010);
        assertEquals(Duration.ofNanos(10), budget.elapsedActiveTime());
        assertThrows(TaskBudgetExceededException.class, () -> budget.checkTimeLimit("after failed approval"));
    }

    private static ToolCall call(String id, String name, Map<String, Object> arguments) {
        return new ToolCall(id, new FunctionCall(0, name, arguments));
    }
}
