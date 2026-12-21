package harness.application.approval;

import harness.agent.budget.TaskBudget;
import harness.cancellation.CancellationToken;

import java.util.Objects;

/** Excludes human decision time from the task deadline and forwards cancellation to the host UI. */
public final class TaskBudgetApprovalHandler implements ApprovalHandler {

    private final ApprovalHandler delegate;
    private final TaskBudget taskBudget;

    public TaskBudgetApprovalHandler(ApprovalHandler delegate, TaskBudget taskBudget) {
        this.delegate = Objects.requireNonNull(delegate, "Approval handler must not be null");
        this.taskBudget = Objects.requireNonNull(taskBudget, "Task budget must not be null");
    }

    @Override
    public boolean requestApproval(ApprovalRequest request) {
        return requestApproval(request, taskBudget.cancellationToken());
    }

    @Override
    public boolean requestApproval(ApprovalRequest request, CancellationToken cancellationToken) {
        Objects.requireNonNull(cancellationToken, "Cancellation token must not be null");
        cancellationToken.throwIfCancellationRequested();
        taskBudget.pause();
        try {
            boolean approved = delegate.requestApproval(request, cancellationToken);
            cancellationToken.throwIfCancellationRequested();
            return approved;
        } finally {
            taskBudget.resume();
        }
    }
}
