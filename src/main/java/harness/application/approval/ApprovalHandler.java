package harness.application.approval;

/** Host-provided port for requesting user approval before a sensitive operation. */
@FunctionalInterface
public interface ApprovalHandler {

    /**
     * Requests approval for an operation.
     *
     * @return true only when the user explicitly approved the request
     */
    boolean requestApproval(ApprovalRequest request);

    /** Safe default for hosts that have not configured an approval UI. */
    static ApprovalHandler denyAll() {
        return request -> false;
    }
}
