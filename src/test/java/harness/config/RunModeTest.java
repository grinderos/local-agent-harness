package harness.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RunModeTest {

    @Test
    void shouldParseThreeUserFacingModes() {
        assertEquals(RunMode.CHAT, RunMode.from("chat"));
        assertEquals(RunMode.PLAN, RunMode.from("plan"));
        assertEquals(RunMode.AGENT, RunMode.from("agent"));
    }

    @Test
    void shouldTreatPreviousPlannedAgentValueAsAgentForCompatibility() {
        assertEquals(RunMode.AGENT, RunMode.from("planned-agent"));
    }

    @Test
    void shouldDefaultToChatForNullOrBlankInput() {
        assertEquals(RunMode.CHAT, RunMode.from(null));
        assertEquals(RunMode.CHAT, RunMode.from("  "));
    }

    @Test
    void shouldRejectUnknownMode() {
        assertThrows(IllegalArgumentException.class, () -> RunMode.from("unknown"));
    }
}
