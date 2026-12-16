package harness.application.approval;

import harness.cancellation.CancellationToken;

import java.util.Objects;

/** Host-provided port for requesting user approval before a sensitive operation. */
@FunctionalInterface
public interface ApprovalHandler {

    /** Requests approval for an operation. */
    boolean requestApproval(ApprovalRequest request);

    /**
     * Cancellation-aware approval hook. Interactive frontends may override this method
     * to close an open approval dialog when the task token is cancelled.
     * Legacy handlers remain compatible; cancellation is checked immediately before
     * and after their existing synchronous approval call.
     */
    default boolean requestApproval(ApprovalRequest request, CancellationToken cancellationToken) {
        Objects.requireNonNull(cancellationToken, "Cancellation token must not be null");
        cancellationToken.throwIfCancellationRequested();
        boolean approved = requestApproval(request);
        cancellationToken.throwIfCancellationRequested();
        return approved;
    }

    /** Safe default for hosts that have not configured an approval UI. */
    static ApprovalHandler denyAll() {
        return request -> false;
    }
}
