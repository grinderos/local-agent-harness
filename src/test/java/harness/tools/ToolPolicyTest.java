package harness.tools;

import harness.config.RunMode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ToolPolicyTest {

    @Test
    void chatMustNotAllowAnyToolCapability() {
        ToolPolicy policy = ToolPolicy.forMode(RunMode.CHAT);

        for (ToolCapability capability : ToolCapability.values()) {
            assertFalse(policy.allows(capability));
        }
    }

    @Test
    void planMustAllowOnlyReadCapabilities() {
        ToolPolicy policy = ToolPolicy.forMode(RunMode.PLAN);

        assertTrue(policy.allows(ToolCapability.READ_WORKSPACE));
        assertTrue(policy.allows(ToolCapability.READ_GIT));
        assertFalse(policy.allows(ToolCapability.WRITE_WORKSPACE));
        assertFalse(policy.allows(ToolCapability.DELETE_WORKSPACE));
        assertFalse(policy.allows(ToolCapability.RUN_BUILD));
    }

    @Test
    void agentMustAllowAllCapabilities() {
        ToolPolicy policy = ToolPolicy.forMode(RunMode.AGENT);

        for (ToolCapability capability : ToolCapability.values()) {
            assertTrue(policy.allows(capability));
        }
    }
}
