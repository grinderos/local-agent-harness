package harness.cancellation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Thread-safe cooperative cancellation signal with callbacks for interruptible resources.
 * Callbacks are invoked once, outside the token lock, when cancellation is requested.
 */
public final class CancellationToken {

    private static final CancellationToken NON_CANCELLABLE = new CancellationToken(false);

    private final Object lock = new Object();
    private final boolean cancellable;
    private final Map<Long, Runnable> callbacks = new LinkedHashMap<>();

    private long callbackSequence;
    private boolean cancellationRequested;
    private String cancellationReason;

    public CancellationToken() {
        this(true);
    }

    private CancellationToken(boolean cancellable) {
        this.cancellable = cancellable;
    }

    /** Returns a shared token that can never be cancelled (for compatibility overloads). */
    public static CancellationToken none() {
        return NON_CANCELLABLE;
    }

    /** Requests cancellation. The first request wins. */
    public boolean cancel(String reason) {
        List<Runnable> toRun;
        synchronized (lock) {
            if (!cancellable || cancellationRequested) {
                return false;
            }
            cancellationReason = reason == null || reason.isBlank() ? "Cancellation requested" : reason.trim();
            cancellationRequested = true;
            toRun = new ArrayList<>(callbacks.values());
            callbacks.clear();
        }

        for (Runnable callback : toRun) {
            runCallback(callback);
        }
        return true;
    }

    public boolean cancel() {
        return cancel("Cancellation requested by user");
    }

    public boolean isCancellationRequested() {
        synchronized (lock) {
            return cancellationRequested;
        }
    }

    public String cancellationReason() {
        synchronized (lock) {
            return cancellationReason;
        }
    }

    public void throwIfCancellationRequested() {
        String reason;
        synchronized (lock) {
            if (!cancellationRequested) {
                return;
            }
            reason = cancellationReason;
        }
        throw new TaskCancelledException(reason);
    }

    /**
     * Registers an action that should release a blocking resource when cancellation occurs.
     * If cancellation already happened, the action is invoked immediately.
     */
    public Registration onCancellation(Runnable callback) {
        Objects.requireNonNull(callback, "Cancellation callback must not be null");
        long callbackId;
        synchronized (lock) {
            if (cancellationRequested) {
                callbackId = -1;
            } else if (!cancellable) {
                return Registration.NO_OP;
            } else {
                callbackId = ++callbackSequence;
                callbacks.put(callbackId, callback);
            }
        }

        if (callbackId == -1) {
            runCallback(callback);
            return Registration.NO_OP;
        }

        long registeredId = callbackId;
        return () -> {
            synchronized (lock) {
                callbacks.remove(registeredId);
            }
        };
    }

    private void runCallback(Runnable callback) {
        try {
            callback.run();
        } catch (RuntimeException exception) {
            System.getLogger(CancellationToken.class.getName()).log(
                    System.Logger.Level.WARNING,
                    "Cancellation callback failed",
                    exception
            );
        }
    }

    @FunctionalInterface
    public interface Registration extends AutoCloseable {
        Registration NO_OP = () -> { };

        @Override
        void close();
    }
}
