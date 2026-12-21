package harness.tools;

import java.util.List;

/** Application-layer callback that durably records an explicitly approved scope extension. */
@FunctionalInterface
public interface ScopeExtensionCommitter {

    /**
     * Commits the approved, workspace-validated paths to the active session plan.
     * Implementations should fail before returning if the session state cannot be persisted.
     */
    void commit(List<String> additionalPaths, String reason);
}
