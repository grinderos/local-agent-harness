package harness.agent.context;

import java.io.IOException;
import java.io.Serial;

/** Raised before a model request when its estimated serialized size exceeds the configured budget. */
public final class ContextLimitExceededException extends IOException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final String phase;
    private final int actualChars;
    private final int maximumChars;

    public ContextLimitExceededException(String phase, int actualChars, int maximumChars) {
        super(buildMessage(phase, actualChars, maximumChars));
        this.phase = phase;
        this.actualChars = actualChars;
        this.maximumChars = maximumChars;
    }

    public String phase() {
        return phase;
    }

    public int actualChars() {
        return actualChars;
    }

    public int maximumChars() {
        return maximumChars;
    }

    private static String buildMessage(String phase, int actualChars, int maximumChars) {
        return "Request context limit exceeded during " + phase + ": "
                + actualChars + " chars; configured maximum is " + maximumChars
                + ". Harness cannot safely reduce this request without dropping protected current instructions "
                + "or breaking an unfinished tool-call sequence. Shorten the current request or increase the configured budget. "
                + "For AGENT tasks, inspect the workspace diff before retrying because earlier tool calls may have changed files.";
    }
}
