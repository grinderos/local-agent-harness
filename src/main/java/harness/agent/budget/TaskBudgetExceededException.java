package harness.agent.budget;

import java.io.IOException;

/** Signals that a task exceeded a configured execution budget or entered a repeated-call loop. */
public final class TaskBudgetExceededException extends IOException {

    private static final long serialVersionUID = 1L;

    public TaskBudgetExceededException(String message) {
        super(message);
    }
}
