package harness.console.approval;

import harness.application.approval.ApprovalRequest;
import harness.application.approval.ApprovalType;
import harness.cancellation.CancellationToken;
import harness.console.ConsoleInput;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PipedReader;
import java.io.PipedWriter;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConsoleApprovalHandlerTest {

    @Test
    void shouldApproveOnlyWhenExactTokenIsEntered() {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (ConsoleInput input = new ConsoleInput(new StringReader("DELETE\n"))) {
            ConsoleApprovalHandler handler = new ConsoleApprovalHandler(
                    input, new PrintStream(output, true, StandardCharsets.UTF_8), Duration.ofSeconds(1));

            assertTrue(handler.requestApproval(ApprovalRequest.deleteFile("src/Example.java")));
            assertTrue(output.toString(StandardCharsets.UTF_8).contains("src/Example.java"));
            assertTrue(output.toString(StandardCharsets.UTF_8).contains("Type DELETE"));
        }
    }

    @Test
    void shouldRejectWrongToken() {
        try (ConsoleInput input = new ConsoleInput(new StringReader("delete\n"))) {
            ConsoleApprovalHandler handler = new ConsoleApprovalHandler(
                    input, new PrintStream(new ByteArrayOutputStream()), Duration.ofSeconds(1));

            assertFalse(handler.requestApproval(ApprovalRequest.deleteFile("src/Example.java")));
        }
    }

    @Test
    void shouldRejectWhenInputEndsBeforeConfirmation() {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (ConsoleInput input = new ConsoleInput(new StringReader(""))) {
            ConsoleApprovalHandler handler = new ConsoleApprovalHandler(
                    input, new PrintStream(output), Duration.ofSeconds(1));

            assertFalse(handler.requestApproval(ApprovalRequest.deleteFile("src/Example.java")));
            assertTrue(output.toString().contains("No confirmation received"));
        }
    }

    @Test
    void shouldRejectApprovalWhenTimeoutExpiresAndKeepLaterInput() throws Exception {
        PipedReader reader = new PipedReader();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (PipedWriter writer = new PipedWriter(reader);
             ConsoleInput input = new ConsoleInput(reader)) {
            ConsoleApprovalHandler handler = new ConsoleApprovalHandler(
                    input, new PrintStream(output, true, StandardCharsets.UTF_8), Duration.ofMillis(100));

            assertFalse(handler.requestApproval(new ApprovalRequest(ApprovalType.RUN_MAVEN, "Run Maven", java.util.Map.of())));
            assertTrue(output.toString(StandardCharsets.UTF_8).contains("Approval timed out"));

            writer.write("/help\n");
            writer.flush();
            assertEquals("/help", input.readLine().orElseThrow());
        }
    }

    private static void awaitWaiting(AtomicReference<Thread> threadReference) throws InterruptedException {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(1);
        while (System.nanoTime() < deadline) {
            Thread thread = threadReference.get();
            if (thread != null && thread.getState() == Thread.State.TIMED_WAITING) {
                return;
            }
            Thread.sleep(5);
        }
        throw new AssertionError("Approval input did not enter its timed wait");
    }

    @Test
    void shouldUseAnOperationSpecificConfirmationTokenAndTenMinuteDefault() {
        assertEquals("RUN", ApprovalType.RUN_MAVEN.confirmationToken());
        assertEquals("APPROVE", ApprovalType.EXECUTE_PLAN.confirmationToken());
        assertEquals("ALLOW", ApprovalType.EXTEND_FILE_SCOPE.confirmationToken());
        assertEquals(Duration.ofMinutes(10), ConsoleApprovalHandler.DEFAULT_APPROVAL_TIMEOUT);
    }

    @Test
    void shouldUseCancellationAwareInputForAnActiveApproval() throws Exception {
        PipedReader reader = new PipedReader();
        try (PipedWriter writer = new PipedWriter(reader);
             ConsoleInput input = new ConsoleInput(reader)) {
            ConsoleApprovalHandler handler = new ConsoleApprovalHandler(
                    input, new PrintStream(new ByteArrayOutputStream()), Duration.ofSeconds(10));
            CancellationToken token = new CancellationToken();
            java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newSingleThreadExecutor();
            AtomicReference<Thread> approvalThread = new AtomicReference<>();
            try {
                java.util.concurrent.Future<Boolean> approval = executor.submit(() -> {
                    approvalThread.set(Thread.currentThread());
                    return handler.requestApproval(ApprovalRequest.executePlan("task", "plan"), token);
                });
                awaitWaiting(approvalThread);
                token.cancel("test cancellation");
                java.util.concurrent.ExecutionException exception = org.junit.jupiter.api.Assertions.assertThrows(
                        java.util.concurrent.ExecutionException.class,
                        () -> approval.get(1, java.util.concurrent.TimeUnit.SECONDS));
                assertTrue(exception.getCause() instanceof harness.cancellation.TaskCancelledException);

                writer.write("/help\n");
                writer.flush();
                assertEquals("/help", input.readLine().orElseThrow());
            } finally {
                executor.shutdownNow();
                assertTrue(executor.awaitTermination(1, java.util.concurrent.TimeUnit.SECONDS));
            }
        }
    }
}
