package harness.cancellation;

import java.util.concurrent.CancellationException;

/** Raised when a user or host application requests cancellation of an active task. */
public final class TaskCancelledException extends CancellationException {

    public TaskCancelledException(String reason) {
        super(reason == null || reason.isBlank() ? "Task was cancelled" : reason);
    }
}
