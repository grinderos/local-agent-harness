package harness.console.event;

import harness.application.event.ApplicationEvent;
import harness.application.event.ApplicationEventPublisher;
import harness.application.event.TaskStateChangedEvent;

import java.io.PrintStream;
import java.util.Objects;

/** Console adapter that displays task lifecycle events without moving task logic into the UI. */
public final class ConsoleEventPublisher implements ApplicationEventPublisher {

    private final PrintStream output;

    public ConsoleEventPublisher(PrintStream output) {
        this.output = Objects.requireNonNull(output, "Output stream must not be null");
    }

    @Override
    public void publish(ApplicationEvent event) {
        Objects.requireNonNull(event, "Application event must not be null");
        if (event instanceof TaskStateChangedEvent taskEvent) {
            String shortTaskId = taskEvent.taskId().toString().substring(0, 8);
            output.printf("[task %s] %s — %s%n",
                    shortTaskId, taskEvent.newState(), taskEvent.message());
            output.flush();
        }
    }
}
