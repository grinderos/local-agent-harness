package harness.execution;

import harness.cancellation.CancellationToken;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/** Contract for launching external processes. */
public interface CommandExecutor {

    /** Starts a command in the supplied working directory. */
    Result execute(List<String> command, Path workingDirectory, Duration timeout)
            throws IOException, InterruptedException;

    /**
     * Cancellation-aware compatibility overload. Implementations that can interrupt
     * a running process should override it; legacy test doubles remain source-compatible.
     */
    default Result execute(
            List<String> command,
            Path workingDirectory,
            Duration timeout,
            CancellationToken cancellationToken
    ) throws IOException, InterruptedException {
        Objects.requireNonNull(cancellationToken, "Cancellation token must not be null");
        cancellationToken.throwIfCancellationRequested();
        Result result = execute(command, workingDirectory, timeout);
        cancellationToken.throwIfCancellationRequested();
        return result;
    }

    record Result(int exitCode, String output, boolean timedOut, boolean outputTruncated) {
        public Result {
            output = output == null ? "" : output;
        }
    }
}
