package harness.console.event;

import harness.application.event.TaskStateChangedEvent;
import harness.application.task.TaskState;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ConsoleEventPublisherTest {

    @Test
    void shouldDisplayTaskStateEvents() {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ConsoleEventPublisher publisher = new ConsoleEventPublisher(
                new PrintStream(output, true, StandardCharsets.UTF_8)
        );
        UUID taskId = UUID.fromString("12345678-1234-1234-1234-123456789012");

        publisher.publish(TaskStateChangedEvent.now(
                UUID.randomUUID(), taskId, TaskState.RESEARCHING, TaskState.PLANNING,
                "Creating a plan from workspace findings"
        ));

        String rendered = output.toString(StandardCharsets.UTF_8);
        assertTrue(rendered.contains("12345678"));
        assertTrue(rendered.contains("PLANNING"));
        assertTrue(rendered.contains("Creating a plan"));
    }
}
