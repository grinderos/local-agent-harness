package harness.console.event;

import harness.agent.event.AgentExecutionEvent;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConsoleAgentTraceTest {

    @Test
    void shouldPrintCompactToolSummaryWithoutDumpingSourceOrToolOutput() {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ConsoleEventPublisher publisher = new ConsoleEventPublisher(
                new PrintStream(output, true, StandardCharsets.UTF_8)
        );
        String source = "class SecretImplementation { /* large source text */ }";
        publisher.onEvent(new AgentExecutionEvent(
                UUID.randomUUID(),
                AgentExecutionEvent.Type.TOOL_COMPLETED,
                4,
                50,
                "call-123",
                "write_file",
                "src/main/java/Example.java (content: " + source.length() + " chars)",
                "{path=src/main/java/Example.java, content=" + source + "}",
                "File saved: " + source,
                true,
                Instant.now()
        ));
        publisher.onEvent(new AgentExecutionEvent(
                UUID.randomUUID(), AgentExecutionEvent.Type.ITERATION_LIMIT_REACHED,
                50, 50, null, null, "Maximum number of iterations reached", null, null, false, Instant.now()
        ));

        String rendered = output.toString(StandardCharsets.UTF_8);
        assertTrue(rendered.contains("[agent 4/50] write_file"));
        assertTrue(rendered.contains("src/main/java/Example.java"));
        assertTrue(rendered.contains(source.length() + " chars"));
        assertTrue(rendered.contains("OK"));
        assertTrue(rendered.contains("Task is incomplete"));
        assertFalse(rendered.contains(source));
        assertFalse(rendered.contains("File saved"));
    }
    @Test
    void shouldAllowExplicitDetailedConsoleTraceForTroubleshooting() {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ConsoleEventPublisher publisher = new ConsoleEventPublisher(
                new PrintStream(output, true, StandardCharsets.UTF_8), true
        );
        String source = "class SecretImplementation { }";
        publisher.onEvent(new AgentExecutionEvent(
                UUID.randomUUID(), AgentExecutionEvent.Type.TOOL_COMPLETED,
                2, 10, "call-details", "write_file", "Example.java (content: " + source.length() + " chars)",
                "{content=" + source + "}", "saved source: " + source, true, Instant.now()
        ));

        String rendered = output.toString(StandardCharsets.UTF_8);
        assertTrue(rendered.contains("arguments: "));
        assertTrue(rendered.contains("result: "));
        assertTrue(rendered.contains(source));
    }

}
