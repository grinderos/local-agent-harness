package harness.agent;

import harness.agent.budget.TaskBudget;
import harness.agent.context.ContextManager;
import harness.api.ChatClient;
import harness.cancellation.CancellationToken;
import harness.cancellation.TaskCancelledException;
import harness.config.RunMode;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.tools.ToolPolicy;
import harness.tools.ToolRegistry;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentCancellationTest {

    @Test
    void shouldFailBeforeCallingModelWhenAlreadyCancelled() {
        CancellationToken token = new CancellationToken();
        token.cancel("pre-cancelled");
        AtomicInteger calls = new AtomicInteger();
        ChatClient client = new ChatClient() {
            @Override
            public String model() {
                return "test-model";
            }

            @Override
            public ChatResponse chat(ChatRequest request) {
                calls.incrementAndGet();
                throw new AssertionError("Model must not be called after cancellation");
            }
        };
        Agent agent = createAgent(client, token);

        assertThrows(TaskCancelledException.class, () -> agent.run("do work"));
        assertEquals(0, calls.get());
    }

    @Test
    void shouldStopAnInFlightCancellableModelRequest() throws Exception {
        CountDownLatch requestStarted = new CountDownLatch(1);
        CountDownLatch cancellationReceived = new CountDownLatch(1);
        CancellationToken token = new CancellationToken();
        ChatClient client = new ChatClient() {
            @Override
            public String model() {
                return "test-model";
            }

            @Override
            public ChatResponse chat(ChatRequest request) {
                throw new AssertionError("Agent must use the cancellation-aware overload");
            }

            @Override
            public ChatResponse chat(ChatRequest request, CancellationToken cancellationToken) {
                requestStarted.countDown();
                try (CancellationToken.Registration ignored = cancellationToken.onCancellation(
                        cancellationReceived::countDown)) {
                    try {
                        if (!cancellationReceived.await(5, TimeUnit.SECONDS)) {
                            throw new AssertionError("Cancellation was not propagated to the client");
                        }
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(exception);
                    }
                }
                cancellationToken.throwIfCancellationRequested();
                return null;
            }
        };
        Agent agent = createAgent(client, token);
        CompletableFuture<String> run = CompletableFuture.supplyAsync(() -> {
            try {
                return agent.run("long running task");
            } catch (IOException exception) {
                throw new java.util.concurrent.CompletionException(exception);
            }
        });

        assertTrue(requestStarted.await(5, TimeUnit.SECONDS));
        assertTrue(token.cancel("cancel in-flight request"));
        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> run.get(5, TimeUnit.SECONDS));
        assertInstanceOf(TaskCancelledException.class, failure.getCause());
    }

    private Agent createAgent(ChatClient client, CancellationToken token) {
        TaskBudget budget = new TaskBudget(Duration.ofMinutes(1), 10, 2, token);
        return new Agent(client, new ToolRegistry(List.of()), "test-model", 5,
                ToolPolicy.forMode(RunMode.AGENT), null, harness.agent.event.AgentExecutionListener.noOp(),
                ContextManager.defaults(), budget);
    }
}
