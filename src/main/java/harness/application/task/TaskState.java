package harness.application.task;

/** Lifecycle states for one PLAN or AGENT task. */
public enum TaskState {
    NEW,
    RESEARCHING,
    PLANNING,
    WAITING_APPROVAL,
    RUNNING,
    COMPLETED,
    PLAN_REJECTED,
    FAILED,
    CANCELLED;

    public boolean isTerminal() {
        return this == COMPLETED || this == PLAN_REJECTED || this == FAILED || this == CANCELLED;
    }

    public boolean canTransitionTo(TaskState next) {
        if (next == null || isTerminal()) {
            return false;
        }
        if (next == FAILED || next == CANCELLED) {
            return true;
        }
        return switch (this) {
            case NEW -> next == RESEARCHING || next == WAITING_APPROVAL || next == RUNNING;
            case RESEARCHING -> next == PLANNING;
            case PLANNING -> next == WAITING_APPROVAL || next == COMPLETED;
            case WAITING_APPROVAL -> next == RUNNING || next == PLAN_REJECTED;
            case RUNNING -> next == COMPLETED;
            case COMPLETED, PLAN_REJECTED, FAILED, CANCELLED -> false;
        };
    }
}
