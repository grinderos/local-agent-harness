package harness.agent.event;

/** Frontend-independent observer for Agent execution details. */
@FunctionalInterface
public interface AgentExecutionListener {

    void onEvent(AgentExecutionEvent event);

    static AgentExecutionListener noOp() {
        return event -> { };
    }
}
