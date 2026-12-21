package harness.tools;

import java.io.Serial;

/** Signals that a tool operation was deliberately not run because a required approval was rejected. */
public final class ToolExecutionRejectedException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public ToolExecutionRejectedException(String message) {
        super(message);
    }
}
