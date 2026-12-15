package harness.application.approval;

import harness.agent.budget.TaskBudget;

import java.util.Objects;

/**
 * Decorates the host approval port so human decision time is excluded from a task's active-time budget.
 */
public final class TaskBudgetApprovalHandler implements ApprovalHandler {

    private final ApprovalHandler delegate;
    private final TaskBudget taskBudget;

    public TaskBudgetApprovalHandler(ApprovalHandler delegate, TaskBudget taskBudget) {
        this.delegate = Objects.requireNonNull(delegate, "Approval handler must not be null");
        this.taskBudget = Objects.requireNonNull(taskBudget, "Task budget must not be null");
    }

    @Override
    public boolean requestApproval(ApprovalRequest request) {
        taskBudget.pause();
        try {
            return delegate.requestApproval(request);
        } finally {
            taskBudget.resume();
        }
    }
}
