package harness.execution;

import harness.cancellation.CancellationToken;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Real process launcher with bounded output capture and process-tree cancellation. */
public class ProcessCommandExecutor implements CommandExecutor {

    private static final int MAX_OUTPUT_CHARS = 30_000;
    private static final long DESCENDANT_TERMINATION_WAIT_MILLIS = 3_000;
    private static final long DESCENDANT_TERMINATION_POLL_MILLIS = 25;

    @Override
    public Result execute(List<String> command, Path workingDirectory, Duration timeout)
            throws IOException, InterruptedException {
        return execute(command, workingDirectory, timeout, CancellationToken.none());
    }

    @Override
    public Result execute(
            List<String> command,
            Path workingDirectory,
            Duration timeout,
            CancellationToken cancellationToken
    ) throws IOException, InterruptedException {
        Objects.requireNonNull(cancellationToken, "Cancellation token must not be null");
        cancellationToken.throwIfCancellationRequested();
        validateArguments(command, workingDirectory, timeout);

        Process process = new ProcessBuilder(command)
                .directory(workingDirectory.toFile())
                .redirectErrorStream(true)
                .start();

        StringBuilder output = new StringBuilder();
        AtomicBoolean outputTruncated = new AtomicBoolean(false);
        AtomicReference<IOException> outputError = new AtomicReference<>();
        Thread outputReader = Thread.ofVirtual()
                .name("process-output-reader")
                .start(() -> readOutput(process, output, outputTruncated, outputError));

        boolean completed;
        try (CancellationToken.Registration ignored = cancellationToken.onCancellation(
                () -> terminateProcessTree(process))) {
            try {
                completed = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException exception) {
                terminateProcessTree(process);
                outputReader.interrupt();
                Thread.currentThread().interrupt();
                cancellationToken.throwIfCancellationRequested();
                throw exception;
            }

            if (!completed) {
                terminateProcessTree(process);
                process.waitFor();
            }

            joinOutputReader(process, outputReader);
            cancellationToken.throwIfCancellationRequested();

            IOException readerException = outputError.get();
            if (readerException != null && completed) {
                throw new IOException("Failed to read process output", readerException);
            }

            String capturedOutput = output.toString();
            if (outputTruncated.get()) {
                capturedOutput += System.lineSeparator()
                        + "[Output truncated: maximum " + MAX_OUTPUT_CHARS + " characters]";
            }
            return new Result(completed ? process.exitValue() : -1,
                    capturedOutput, !completed, outputTruncated.get());
        } finally {
            if (process.isAlive()) {
                terminateProcessTree(process);
            }
        }
    }

    private void validateArguments(List<String> command, Path workingDirectory, Duration timeout) {
        if (command == null || command.isEmpty()
                || command.stream().anyMatch(value -> value == null || value.isBlank())) {
            throw new IllegalArgumentException("Command must contain non-empty arguments");
        }
        if (workingDirectory == null || !Files.isDirectory(workingDirectory)) {
            throw new IllegalArgumentException("Working directory must be an existing directory");
        }
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("Timeout must be greater than zero");
        }
    }

    private void joinOutputReader(Process process, Thread outputReader) throws IOException, InterruptedException {
        outputReader.join(5_000);
        if (outputReader.isAlive()) {
            process.getInputStream().close();
            outputReader.interrupt();
            outputReader.join(1_000);
        }
    }

    private void readOutput(
            Process process,
            StringBuilder output,
            AtomicBoolean outputTruncated,
            AtomicReference<IOException> outputError
    ) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            char[] buffer = new char[4096];
            int charsRead;
            while ((charsRead = reader.read(buffer)) != -1) {
                synchronized (output) {
                    int remaining = MAX_OUTPUT_CHARS - output.length();
                    if (remaining > 0) {
                        output.append(buffer, 0, Math.min(remaining, charsRead));
                    }
                    if (charsRead > remaining) {
                        outputTruncated.set(true);
                    }
                }
            }
        } catch (IOException exception) {
            outputError.set(exception);
        }
    }

    /**
     * Terminates descendants before the parent and waits briefly for the operating system
     * to report their exit. A successful destroyForcibly() call only requests termination;
     * it does not mean that the child has already stopped.
     */
    private void terminateProcessTree(Process process) {
        List<ProcessHandle> descendants = List.of();
        try {
            descendants = process.toHandle().descendants().toList();
        } catch (RuntimeException exception) {
            System.getLogger(ProcessCommandExecutor.class.getName()).log(
                    System.Logger.Level.WARNING, "Failed to enumerate child processes", exception);
        }

        for (ProcessHandle descendant : descendants) {
            destroyForcibly(descendant);
        }
        process.destroyForcibly();
        awaitDescendantsTermination(descendants);
    }

    private void awaitDescendantsTermination(List<ProcessHandle> descendants) {
        long deadline = System.nanoTime()
                + TimeUnit.MILLISECONDS.toNanos(DESCENDANT_TERMINATION_WAIT_MILLIS);
        while (System.nanoTime() < deadline) {
            boolean anyAlive = false;
            for (ProcessHandle descendant : descendants) {
                if (descendant.isAlive()) {
                    anyAlive = true;
                    destroyForcibly(descendant);
                }
            }
            if (!anyAlive) {
                return;
            }
            try {
                TimeUnit.MILLISECONDS.sleep(DESCENDANT_TERMINATION_POLL_MILLIS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void destroyForcibly(ProcessHandle process) {
        try {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        } catch (RuntimeException exception) {
            System.getLogger(ProcessCommandExecutor.class.getName()).log(
                    System.Logger.Level.WARNING, "Failed to terminate process " + process.pid(), exception);
        }
    }
}
