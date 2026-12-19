package harness.tools;

import harness.config.RunMode;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/** Immutable capability policy derived from the user-selected run mode. */
public final class ToolPolicy {

    private final RunMode mode;
    private final Set<ToolCapability> allowedCapabilities;

    private ToolPolicy(RunMode mode, Set<ToolCapability> allowedCapabilities) {
        this.mode = Objects.requireNonNull(mode, "Run mode must not be null");
        this.allowedCapabilities = Set.copyOf(allowedCapabilities);
    }

    public static ToolPolicy forMode(RunMode mode) {
        Objects.requireNonNull(mode, "Run mode must not be null");

        return switch (mode) {
            case CHAT -> new ToolPolicy(mode, Set.of());
            case PLAN -> new ToolPolicy(mode, Set.of(
                    ToolCapability.READ_WORKSPACE,
                    ToolCapability.READ_GIT,
                    ToolCapability.RUN_BUILD
            ));
            case AGENT -> new ToolPolicy(mode, EnumSet.allOf(ToolCapability.class));
        };
    }

    public RunMode mode() {
        return mode;
    }

    public Set<ToolCapability> allowedCapabilities() {
        return allowedCapabilities;
    }

    public boolean allows(ToolCapability capability) {
        return allowedCapabilities.contains(Objects.requireNonNull(capability, "Tool capability must not be null"));
    }
}
