package harness.application.event;

/** Publishes application events to the active frontend or other application subscribers. */
@FunctionalInterface
public interface ApplicationEventPublisher {

    void publish(ApplicationEvent event);

    static ApplicationEventPublisher noOp() {
        return event -> { };
    }
}
