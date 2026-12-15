package harness.agent.planning;

import harness.agent.context.ContextLimitExceededException;
import harness.agent.context.ContextManager;
import harness.api.ChatClient;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TaskPlannerContextManagerTest {

    @Test
    void shouldRejectOversizedPlanningRequestBeforeCallingTheProvider() {
        AtomicInteger calls = new AtomicInteger();
        ChatClient client = new ChatClient() {
            @Override
            public String model() {
                return "test-model";
            }

            @Override
            public ChatResponse chat(ChatRequest request) throws IOException {
                calls.incrementAndGet();
                throw new IOException("The provider must not be called for an oversized request");
            }
        };
        TaskPlanner planner = new TaskPlanner(client, client.model(), new ContextManager(256, 128));

        assertThrows(
                ContextLimitExceededException.class,
                () -> planner.createPlan("Implement this task: " + "x".repeat(1_000))
        );
        assertEquals(0, calls.get());
    }
}
