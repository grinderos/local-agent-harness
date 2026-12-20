package harness.console;

import harness.cancellation.CancellationToken;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Scanner;
import java.util.WeakHashMap;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The single owner of console input. A dedicated daemon reader turns physical input into queued lines;
 * the REPL and approval handler consume those lines through this class only.
 *
 * <p>Approval reads temporarily take priority over a waiting normal read. If an approval times out
 * or is cancelled, later lines remain queued for the normal REPL instead of being consumed by a
 * stale approval reader.</p>
 */
public final class ConsoleInput implements AutoCloseable {

    private static final Map<Scanner, WeakReference<ConsoleInput>> LEGACY_SCANNER_INPUTS = new WeakHashMap<>();

    private final BufferedReader reader;
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition inputAvailable = lock.newCondition();
    private final Deque<InputEvent> inputEvents = new ArrayDeque<>();
    private final Thread readerThread;

    private boolean approvalReadPending;
    private boolean normalReadPending;
    private boolean endOfInputConsumed;
    private boolean closed;

    /** Creates the production console input using UTF-8. */
    public ConsoleInput(InputStream input) {
        this(new InputStreamReader(Objects.requireNonNull(input, "Input stream must not be null"),
                StandardCharsets.UTF_8));
    }

    /** Creates console input from a reader. Primarily useful for tests and embedded console hosts. */
    public ConsoleInput(Reader input) {
        Objects.requireNonNull(input, "Input reader must not be null");
        this.reader = input instanceof BufferedReader bufferedReader ? bufferedReader : new BufferedReader(input);
        this.readerThread = new Thread(this::readPhysicalInput, "harness-console-input");
        this.readerThread.setDaemon(true);
        this.readerThread.start();
    }

    /**
     * Compatibility adapter for older callers that already supply a Scanner. The scanner is still
     * read by this ConsoleInput's sole background reader, never by the REPL or approval handler.
     * Repeated adapters for the same Scanner share one ConsoleInput instance.
     */
    @Deprecated(forRemoval = true)
    public static ConsoleInput shared(Scanner scanner) {
        Objects.requireNonNull(scanner, "Input scanner must not be null");
        synchronized (LEGACY_SCANNER_INPUTS) {
            WeakReference<ConsoleInput> reference = LEGACY_SCANNER_INPUTS.get(scanner);
            ConsoleInput existing = reference == null ? null : reference.get();
            if (existing != null) {
                return existing;
            }
            ConsoleInput created = new ConsoleInput(new ScannerReader(scanner));
            LEGACY_SCANNER_INPUTS.put(scanner, new WeakReference<>(created));
            return created;
        }
    }

    /** Blocks until the next ordinary console line is available or EOF is reached. */
    public Optional<String> readLine() throws IOException {
        try {
            lock.lockInterruptibly();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Console input was interrupted", exception);
        }

        if (normalReadPending) {
            lock.unlock();
            throw new IllegalStateException("Only one normal console read may be active");
        }
        normalReadPending = true;
        try {
            while (true) {
                if (!approvalReadPending && !inputEvents.isEmpty()) {
                    return consumeNormalEvent(inputEvents.removeFirst());
                }
                if (endOfInputConsumed || (closed && inputEvents.isEmpty())) {
                    return Optional.empty();
                }
                inputAvailable.await();
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Console input was interrupted", exception);
        } finally {
            normalReadPending = false;
            inputAvailable.signalAll();
            lock.unlock();
        }
    }

    /**
     * Waits for the next line on behalf of an approval request. The deadline applies to the time
     * at which the physical line reaches this queue. A line arriving after the deadline is left
     * untouched for the normal REPL.
     */
    public ReadResult readApprovalLine(Duration timeout, CancellationToken cancellationToken) throws IOException {
        Objects.requireNonNull(timeout, "Approval timeout must not be null");
        Objects.requireNonNull(cancellationToken, "Cancellation token must not be null");
        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("Approval timeout must be greater than zero");
        }
        long timeoutNanos;
        try {
            timeoutNanos = timeout.toNanos();
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("Approval timeout is too large", exception);
        }

        cancellationToken.throwIfCancellationRequested();
        long deadlineNanos = System.nanoTime() + timeoutNanos;

        lock.lock();
        try {
            if (approvalReadPending) {
                throw new IllegalStateException("An approval input request is already active");
            }
            approvalReadPending = true;
            inputAvailable.signalAll();
        } finally {
            lock.unlock();
        }

        CancellationToken.Registration cancellationRegistration =
                cancellationToken.onCancellation(this::signalWaiters);
        try {
            try {
                lock.lockInterruptibly();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IOException("Approval input was interrupted", exception);
            }
            try {
                while (true) {
                    cancellationToken.throwIfCancellationRequested();

                    if (!inputEvents.isEmpty() && arrivedByDeadline(inputEvents.peekFirst(), deadlineNanos)) {
                        return consumeApprovalEvent(inputEvents.removeFirst());
                    }
                    if (closed && inputEvents.isEmpty()) {
                        return ReadResult.endOfInput();
                    }

                    long remainingNanos = deadlineNanos - System.nanoTime();
                    if (remainingNanos <= 0) {
                        return ReadResult.timedOut();
                    }
                    inputAvailable.awaitNanos(remainingNanos);
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IOException("Approval input was interrupted", exception);
            } finally {
                lock.unlock();
            }
        } finally {
            finishApprovalRead();
            cancellationRegistration.close();
        }
    }

    /**
     * Closes this input coordinator and wakes waiting consumers. The underlying reader is not closed:
     * closing a BufferedReader blocked on System.in can itself block, and System.in belongs to the host
     * process rather than to this frontend component. The physical reader thread is daemonized.
     */
    @Override
    public void close() {
        lock.lock();
        try {
            if (closed) {
                return;
            }
            closed = true;
            inputAvailable.signalAll();
        } finally {
            lock.unlock();
        }
    }

    private void readPhysicalInput() {
        try {
            while (true) {
                String line = reader.readLine();
                if (line == null) {
                    enqueue(new EndEvent(System.nanoTime()));
                    return;
                }
                enqueue(new LineEvent(line, System.nanoTime()));
            }
        } catch (IOException exception) {
            enqueue(new FailureEvent(exception, System.nanoTime()));
        } catch (RuntimeException exception) {
            enqueue(new FailureEvent(new IOException("Console input reader failed", exception), System.nanoTime()));
        }
    }

    private void enqueue(InputEvent event) {
        lock.lock();
        try {
            if (!closed) {
                inputEvents.addLast(event);
                inputAvailable.signalAll();
            }
        } finally {
            lock.unlock();
        }
    }

    private void signalWaiters() {
        lock.lock();
        try {
            inputAvailable.signalAll();
        } finally {
            lock.unlock();
        }
    }

    private void finishApprovalRead() {
        lock.lock();
        try {
            approvalReadPending = false;
            inputAvailable.signalAll();
        } finally {
            lock.unlock();
        }
    }

    private boolean arrivedByDeadline(InputEvent event, long deadlineNanos) {
        return event.receivedAtNanos() - deadlineNanos <= 0;
    }

    private Optional<String> consumeNormalEvent(InputEvent event) throws IOException {
        if (event instanceof LineEvent lineEvent) {
            return Optional.of(lineEvent.line());
        }
        if (event instanceof EndEvent) {
            endOfInputConsumed = true;
            return Optional.empty();
        }
        endOfInputConsumed = true;
        throw new IOException("Failed to read console input", ((FailureEvent) event).cause());
    }

    private ReadResult consumeApprovalEvent(InputEvent event) throws IOException {
        if (event instanceof LineEvent lineEvent) {
            return ReadResult.line(lineEvent.line());
        }
        if (event instanceof EndEvent) {
            endOfInputConsumed = true;
            return ReadResult.endOfInput();
        }
        endOfInputConsumed = true;
        throw new IOException("Failed to read console approval input", ((FailureEvent) event).cause());
    }

    public enum ReadStatus {
        LINE,
        TIMED_OUT,
        END_OF_INPUT
    }

    public record ReadResult(ReadStatus status, String line) {
        public ReadResult {
            Objects.requireNonNull(status, "Read status must not be null");
            if ((status == ReadStatus.LINE) == (line == null)) {
                throw new IllegalArgumentException("Only a LINE result may contain a line");
            }
        }

        private static ReadResult line(String line) {
            return new ReadResult(ReadStatus.LINE, Objects.requireNonNull(line));
        }

        private static ReadResult timedOut() {
            return new ReadResult(ReadStatus.TIMED_OUT, null);
        }

        private static ReadResult endOfInput() {
            return new ReadResult(ReadStatus.END_OF_INPUT, null);
        }
    }

    private sealed interface InputEvent permits LineEvent, EndEvent, FailureEvent {
        long receivedAtNanos();
    }

    private record LineEvent(String line, long receivedAtNanos) implements InputEvent {
    }

    private record EndEvent(long receivedAtNanos) implements InputEvent {
    }

    private record FailureEvent(IOException cause, long receivedAtNanos) implements InputEvent {
    }

    /** Reader bridge used only by the deprecated Scanner compatibility adapter. */
    private static final class ScannerReader extends Reader {
        private final Scanner scanner;
        private String currentLine = "";
        private int position;
        private boolean readerClosed;

        private ScannerReader(Scanner scanner) {
            this.scanner = scanner;
        }

        @Override
        public int read(char[] buffer, int offset, int length) throws IOException {
            Objects.checkFromIndexSize(offset, length, buffer.length);
            if (readerClosed) {
                throw new IOException("Scanner reader is closed");
            }
            if (length == 0) {
                return 0;
            }
            if (position >= currentLine.length()) {
                if (!scanner.hasNextLine()) {
                    return -1;
                }
                currentLine = scanner.nextLine() + System.lineSeparator();
                position = 0;
            }
            int count = Math.min(length, currentLine.length() - position);
            currentLine.getChars(position, position + count, buffer, offset);
            position += count;
            return count;
        }

        @Override
        public void close() {
            readerClosed = true;
        }
    }
}
