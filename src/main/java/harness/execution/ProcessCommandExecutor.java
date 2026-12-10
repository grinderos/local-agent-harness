package harness.execution;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Реальный запуск внешних процессов.
 */
public class ProcessCommandExecutor implements CommandExecutor {

    private static final int MAX_OUTPUT_CHARS = 30_000;

    @Override
    public CommandExecutor.Result execute(List<String> command, Path workingDirectory, Duration timeout)
            throws IOException, InterruptedException {

        validateArguments(command, workingDirectory, timeout);

        ProcessBuilder processBuilder = new ProcessBuilder(command)
                .directory(workingDirectory.toFile())
                .redirectErrorStream(true);

        Process process = processBuilder.start();

        StringBuilder output = new StringBuilder();

        AtomicBoolean outputTruncated = new AtomicBoolean(false);
        AtomicReference<IOException> outputError = new AtomicReference<>();

        // Отдельный поток читает вывод процесса.
        // Он продолжает читать данные даже после достижения лимита,
        // но сохраняет только первые MAX_OUTPUT_CHARS символов.
        Thread outputReader = Thread.ofVirtual()
                .name("process-output-reader")
                .start(() -> readOutput(process, output, outputTruncated, outputError));

        boolean completed;

        try {
            completed = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);

        } catch (InterruptedException e) {
            terminateProcessTree(process);
            outputReader.interrupt();

            Thread.currentThread().interrupt();
            throw e;
        }

        if (!completed) {
            terminateProcessTree(process);
            process.waitFor();
        }

        // После завершения процесса ожидаем, пока поток дочитает вывод.
        outputReader.join(5_000);

        if (outputReader.isAlive()) {
            process.getInputStream().close();
            outputReader.interrupt();
            outputReader.join(1_000);
        }

        IOException readerException = outputError.get();

        if (readerException != null && completed) {
            throw new IOException("Failed to read process output", readerException);
        }

        String capturedOutput = output.toString();

        if (outputTruncated.get()) {
            capturedOutput += System.lineSeparator() + "[Output truncated: maximum " + MAX_OUTPUT_CHARS + " characters]";
        }

        return new CommandExecutor.Result(completed ? process.exitValue() : -1,
                capturedOutput,
                !completed,
                outputTruncated.get()
        );
    }

    private void validateArguments(List<String> command, Path workingDirectory, Duration timeout) {

        if (command == null || command.isEmpty() || command.stream().anyMatch(value -> value == null || value.isBlank())) {
            throw new IllegalArgumentException("Command must contain non-empty arguments");
        }

        if (workingDirectory == null || !Files.isDirectory(workingDirectory)) {
            throw new IllegalArgumentException("Working directory must be an existing directory");
        }

        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("Timeout must be greater than zero");
        }
    }

    private void readOutput(Process process, StringBuilder output, AtomicBoolean outputTruncated, AtomicReference<IOException> outputError) {
        try (BufferedReader reader =
                     new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            char[] buffer = new char[4096];
            int charsRead;

            while ((charsRead = reader.read(buffer)) != -1) {

                synchronized (output) {
                    int remaining = MAX_OUTPUT_CHARS - output.length();

                    if (remaining > 0) {
                        int charsToAppend = Math.min(remaining, charsRead);
                        output.append(buffer, 0, charsToAppend);
                    }

                    if (charsRead > remaining) {
                        outputTruncated.set(true);
                    }
                }
            }

        } catch (IOException e) {
            outputError.set(e);
        }
    }

    /**
     * Завершает процесс и все его дочерние процессы.
     * Это важно для Maven, который может запускать отдельные JVM
     * во время выполнения тестов.
     */
    private void terminateProcessTree(Process process) {

        process.toHandle()
                .descendants()
                .forEach(ProcessHandle::destroyForcibly);

        process.destroyForcibly();
    }
}
