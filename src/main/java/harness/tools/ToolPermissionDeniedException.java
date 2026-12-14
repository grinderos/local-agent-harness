package harness.tools;

/** Raised when a tool call is not permitted by the active run-mode policy. */
public class ToolPermissionDeniedException extends SecurityException {

    public ToolPermissionDeniedException(String toolName, ToolCapability capability, ToolPolicy policy) {
        super("Tool '" + toolName + "' requires capability " + capability
                + ", which is not allowed in mode " + policy.mode());
    }
}
