package harness.tools;

import harness.config.RunMode;
import harness.model.FunctionCall;
import harness.model.FunctionDefinition;
import harness.model.ToolCall;
import harness.model.ToolDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ToolRegistryTest {

    @Test
    void shouldFilterDefinitionsForPlanMode() {
        CountingTool read = new CountingTool("read_file", ToolCapability.READ_WORKSPACE);
        CountingTool git = new CountingTool("git_diff", ToolCapability.READ_GIT);
        CountingTool write = new CountingTool("write_file", ToolCapability.WRITE_WORKSPACE);
        CountingTool delete = new CountingTool("delete_file", ToolCapability.DELETE_WORKSPACE);
        CountingTool maven = new CountingTool("maven", ToolCapability.RUN_BUILD);
        ToolRegistry registry = new ToolRegistry(List.of(read, git, write, delete, maven));

        List<String> names = registry.getDefinitions(ToolPolicy.forMode(RunMode.PLAN)).stream()
                .map(definition -> definition.function().name())
                .toList();

        assertEquals(List.of("read_file", "git_diff", "maven"), names);
    }

    @Test
    void shouldRejectDirectDispatchOfForbiddenTool() {
        CountingTool write = new CountingTool("write_file", ToolCapability.WRITE_WORKSPACE);
        ToolRegistry registry = new ToolRegistry(List.of(write));
        ToolCall call = new ToolCall("call-1", new FunctionCall(0, "write_file", Map.of()));

        assertThrows(ToolPermissionDeniedException.class,
                () -> registry.execute(call, ToolPolicy.forMode(RunMode.PLAN)));
        assertEquals(0, write.invocations.get());
    }

    @Test
    void shouldRejectAllDispatchInChatMode() {
        CountingTool read = new CountingTool("read_file", ToolCapability.READ_WORKSPACE);
        ToolRegistry registry = new ToolRegistry(List.of(read));
        ToolCall call = new ToolCall("call-1", new FunctionCall(0, "read_file", Map.of()));

        assertEquals(List.of(), registry.getDefinitions(ToolPolicy.forMode(RunMode.CHAT)));
        assertThrows(ToolPermissionDeniedException.class,
                () -> registry.execute(call, ToolPolicy.forMode(RunMode.CHAT)));
        assertEquals(0, read.invocations.get());
    }

    @Test
    void shouldAllowAllRegisteredToolsInAgentMode() {
        CountingTool write = new CountingTool("write_file", ToolCapability.WRITE_WORKSPACE);
        ToolRegistry registry = new ToolRegistry(List.of(write));
        ToolCall call = new ToolCall("call-1", new FunctionCall(0, "write_file", Map.of()));

        assertEquals("executed", registry.execute(call, ToolPolicy.forMode(RunMode.AGENT)));
        assertEquals(1, write.invocations.get());
    }

    @Test
    void shouldFailClosedWhenToolHasNoCapabilityClassification() {
        AgentTool unknownTool = new AgentTool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition("function", new FunctionDefinition(
                        "custom_unknown",
                        "Unclassified test tool",
                        Map.of("type", "object", "properties", Map.of())
                ));
            }

            @Override
            public String execute(Map<String, Object> arguments) {
                return "executed";
            }
        };

        assertThrows(IllegalArgumentException.class, () -> new ToolRegistry(List.of(unknownTool)));
    }

    private static class CountingTool implements AgentTool {

        private final String name;
        private final ToolCapability capability;
        private final AtomicInteger invocations = new AtomicInteger();

        private CountingTool(String name, ToolCapability capability) {
            this.name = name;
            this.capability = capability;
        }

        @Override
        public ToolCapability capability() {
            return capability;
        }

        @Override
        public ToolDefinition definition() {
            return new ToolDefinition("function", new FunctionDefinition(
                    name,
                    "Test tool",
                    Map.of("type", "object", "properties", Map.of())
            ));
        }

        @Override
        public String execute(Map<String, Object> arguments) {
            invocations.incrementAndGet();
            return "executed";
        }
    }
}
