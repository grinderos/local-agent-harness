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

class ConsoleEventPublisherOutcomeTest {

    @Test
    void shouldNotTreatCancelledWordInSuccessfulSearchResultAsTaskCancellation() {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ConsoleEventPublisher publisher = new ConsoleEventPublisher(
                new PrintStream(output, true, StandardCharsets.UTF_8)
        );
        publisher.onEvent(new AgentExecutionEvent(
                UUID.randomUUID(), AgentExecutionEvent.Type.TOOL_COMPLETED,
                5, 50, "search-call", "search_files", "name=.java in src", null,
                "Found 1 file(s):\n- src/main/java/harness/cancellation/TaskCancelledException.java\nSearch completed.",
                true, Instant.now()
        ));

        String rendered = output.toString(StandardCharsets.UTF_8);
        assertTrue(rendered.contains("[agent 5/50] search_files"));
        assertTrue(rendered.endsWith("OK" + System.lineSeparator()));
        assertFalse(rendered.contains("CANCELLED"));
    }

    @Test
    void shouldLabelExplicitDeleteApprovalRejectionWithoutCallingItCancellation() {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ConsoleEventPublisher publisher = new ConsoleEventPublisher(
                new PrintStream(output, true, StandardCharsets.UTF_8)
        );
        publisher.onEvent(new AgentExecutionEvent(
                UUID.randomUUID(), AgentExecutionEvent.Type.TOOL_COMPLETED,
                2, 50, "delete-call", "delete_file", "marker.txt", null,
                "Deletion cancelled by user: marker.txt", true, Instant.now()
        ));

        String rendered = output.toString(StandardCharsets.UTF_8);
        assertTrue(rendered.contains("APPROVAL REJECTED"));
        assertFalse(rendered.contains("CANCELLED"));
    }
}
