package harness.application.approval;

/** Categories of operations that require explicit user approval. */
public enum ApprovalType {

    DELETE_FILE("DELETE"),
    RUN_MAVEN("RUN"),
    EXECUTE_PLAN("APPROVE"),
    EXTEND_FILE_SCOPE("ALLOW");

    private final String confirmationToken;

    ApprovalType(String confirmationToken) {
        this.confirmationToken = confirmationToken;
    }

    /** Exact token the active frontend must receive to approve this operation. */
    public String confirmationToken() {
        return confirmationToken;
    }
}
