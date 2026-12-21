package harness.application.session;

/** One-shot instruction applied to the next non-empty message sent in PLAN or AGENT mode. */
public enum PlanCommand {
    NEW,
    UPDATE
}
