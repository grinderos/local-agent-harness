package harness.agent.budget;

import java.time.Duration;
import java.util.Objects;

/**
 * Immutable limits used to create one independent budget for each PLAN or AGENT task.
 * The identical-call threshold is independent of the total-call budget; the lower
 * effective limit naturally wins during reservation.
 */
public record TaskBudgetSettings(
        Duration maxDuration,
        int maxToolCalls,
        int maxIdenticalToolCalls
) {

    public TaskBudgetSettings {
        Objects.requireNonNull(maxDuration, "Maximum task duration must not be null");
        if (maxDuration.isZero() || maxDuration.isNegative()) {
            throw new IllegalArgumentException("Maximum task duration must be greater than zero");
        }
        try {
            maxDuration.toNanos();
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("Maximum task duration is too large", exception);
        }
        if (maxToolCalls <= 0) {
            throw new IllegalArgumentException("Maximum task tool calls must be greater than zero");
        }
        if (maxIdenticalToolCalls <= 0) {
            throw new IllegalArgumentException(
                    "Maximum identical tool calls must be greater than zero"
            );
        }
    }

    public static TaskBudgetSettings defaults() {
        return new TaskBudgetSettings(Duration.ofMinutes(30), 100, 2);
    }

    public TaskBudget newBudget() {
        return new TaskBudget(maxDuration, maxToolCalls, maxIdenticalToolCalls);
    }
}
