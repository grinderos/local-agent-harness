package harness.agent.planning;

import harness.agent.budget.TaskBudget;
import harness.agent.budget.TaskBudgetExceededException;
import harness.agent.context.ContextManager;
import harness.api.ChatClient;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TaskPlannerTaskBudgetTest {

    @Test
    void shouldCheckDeadlineBeforeCallingModel() {
        AtomicInteger calls = new AtomicInteger();
        ChatClient client = new ChatClient() {
            @Override
            public String model() {
                return "planner-budget-test";
            }

            @Override
            public ChatResponse chat(ChatRequest request) {
                calls.incrementAndGet();
                return null;
            }
        };
        TaskBudget expiredBudget = new TaskBudget(Duration.ofNanos(1), 5, 2);
        TaskPlanner planner = new TaskPlanner(
                client, client.model(), ContextManager.defaults(), expiredBudget);

        assertThrows(
                TaskBudgetExceededException.class,
                () -> planner.createPlan("Implement a feature", "Research findings")
        );
        assertEquals(0, calls.get());
    }
}
