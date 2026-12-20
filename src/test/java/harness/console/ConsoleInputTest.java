package harness.console;

import harness.cancellation.CancellationToken;
import org.junit.jupiter.api.Test;

import java.io.PipedReader;
import java.io.PipedWriter;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConsoleInputTest {

    @Test
    void shouldPreserveLineOrderAcrossNormalAndApprovalReads() throws Exception {
        try (ConsoleInput input = new ConsoleInput(new StringReader("/send\nRUN\n/help\n"))) {
            assertEquals(Optional.of("/send"), input.readLine());

            ConsoleInput.ReadResult approval = input.readApprovalLine(
                    Duration.ofSeconds(1), CancellationToken.none());

            assertEquals(ConsoleInput.ReadStatus.LINE, approval.status());
            assertEquals("RUN", approval.line());
            assertEquals(Optional.of("/help"), input.readLine());
            assertTrue(input.readLine().isEmpty());
        }
    }

    @Test
    void shouldLeaveInputArrivingAfterApprovalTimeoutForTheNormalPrompt() throws Exception {
        PipedReader reader = new PipedReader();
        try (PipedWriter writer = new PipedWriter(reader);
             ConsoleInput input = new ConsoleInput(reader)) {
            ConsoleInput.ReadResult result = input.readApprovalLine(
                    Duration.ofMillis(100), CancellationToken.none());

            assertEquals(ConsoleInput.ReadStatus.TIMED_OUT, result.status());

            writer.write("/help\n");
            writer.flush();
            assertEquals(Optional.of("/help"), input.readLine());
        }
    }

    @Test
    void shouldRouteTheNextLineToApprovalAheadOfAnAlreadyWaitingNormalReader() throws Exception {
        PipedReader reader = new PipedReader();
        try (PipedWriter writer = new PipedWriter(reader);
             ConsoleInput input = new ConsoleInput(reader)) {
            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                CountDownLatch normalReadStarted = new CountDownLatch(1);
                AtomicReference<Thread> normalReaderThread = new AtomicReference<>();
                Future<Optional<String>> normalRead = executor.submit(() -> {
                    normalReaderThread.set(Thread.currentThread());
                    normalReadStarted.countDown();
                    return input.readLine();
                });
                assertTrue(normalReadStarted.await(1, TimeUnit.SECONDS));
                awaitWaiting(normalReaderThread, false);

                AtomicReference<Thread> approvalReaderThread = new AtomicReference<>();
                Future<ConsoleInput.ReadResult> approvalRead = executor.submit(() -> {
                    approvalReaderThread.set(Thread.currentThread());
                    return input.readApprovalLine(Duration.ofSeconds(2), CancellationToken.none());
                });
                awaitWaiting(approvalReaderThread, true);
                writer.write("RUN\n/help\n");
                writer.flush();

                ConsoleInput.ReadResult approval = approvalRead.get(1, TimeUnit.SECONDS);
                assertEquals(ConsoleInput.ReadStatus.LINE, approval.status());
                assertEquals("RUN", approval.line());
                assertEquals(Optional.of("/help"), normalRead.get(1, TimeUnit.SECONDS));
            } finally {
                executor.shutdownNow();
                assertTrue(executor.awaitTermination(1, TimeUnit.SECONDS));
            }
        }
    }

    @Test
    void shouldTreatReaderFailureAsTerminalAfterApprovalRead() throws Exception {
        Reader failingReader = new Reader() {
            @Override
            public int read(char[] buffer, int offset, int length) throws IOException {
                throw new IOException("simulated console input failure");
            }

            @Override
            public void close() {
            }
        };
        try (ConsoleInput input = new ConsoleInput(failingReader)) {
            org.junit.jupiter.api.Assertions.assertThrows(IOException.class,
                    () -> input.readApprovalLine(Duration.ofSeconds(1), CancellationToken.none()));
            assertFalse(input.readLine().isPresent());
        }
    }

    private static void awaitWaiting(AtomicReference<Thread> threadReference, boolean timed) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
        while (System.nanoTime() < deadline) {
            Thread thread = threadReference.get();
            if (thread != null && (thread.getState() == Thread.State.WAITING
                    || (timed && thread.getState() == Thread.State.TIMED_WAITING))) {
                return;
            }
            Thread.sleep(5);
        }
        throw new AssertionError("Input consumer did not enter its waiting state");
    }

    @Test
    void shouldRejectInvalidApprovalTimeout() throws Exception {
        try (ConsoleInput input = new ConsoleInput(new StringReader(""))) {
            org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                    () -> input.readApprovalLine(Duration.ZERO, CancellationToken.none()));
            assertFalse(input.readLine().isPresent());
        }
    }
}
