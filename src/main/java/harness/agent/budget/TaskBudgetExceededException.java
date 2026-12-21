package harness.agent.budget;

import java.io.IOException;
import java.io.Serial;

/** Signals that a task exceeded a configured execution budget or entered a repeated-call loop. */
public final class TaskBudgetExceededException extends IOException {

    @Serial
    private static final long serialVersionUID = 1L;

    public TaskBudgetExceededException(String message) {
        super(message);
    }
}
