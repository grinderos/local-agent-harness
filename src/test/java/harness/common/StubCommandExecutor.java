package harness.common;

import harness.execution.CommandExecutor;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Queue;

public class StubCommandExecutor implements CommandExecutor {

    private List<String> command;
    private final List<List<String>> commands = new ArrayList<>();

    private Path workingDirectory;
    private Duration timeout;
    private int calls;

    private Result result;

    private final Queue<Result> queuedResults = new ArrayDeque<>();

    public StubCommandExecutor(String resultOutput) {
        this.result = new Result(0, resultOutput, false, false);
    }

    @Override
    public Result execute(List<String> command, Path workingDirectory, Duration timeout) {
        this.command = List.copyOf(command);
        this.commands.add(this.command);
        this.workingDirectory = workingDirectory;
        this.timeout = timeout;
        this.calls++;

        return queuedResults.isEmpty() ? result : queuedResults.poll();
    }

    public Result getResult() {
        return result;
    }

    public void setResult(Result result) {
        this.result = result;
        queuedResults.clear();
    }

    /**
     * Задаёт последовательные результаты для следующих вызовов execute().
     */
    public void setResults(Result... results) {
        queuedResults.clear();
        queuedResults.addAll(Arrays.asList(results));
    }

    public List<String> getCommand() {
        return command;
    }

    /**
     * Возвращает все команды в порядке их выполнения.
     */
    public List<List<String>> getCommands() {
        return commands.stream()
                .map(List::copyOf)
                .toList();
    }

    public Path getWorkingDirectory() {
        return workingDirectory;
    }

    public Duration getTimeout() {
        return timeout;
    }

    public int getCalls() {
        return calls;
    }
}
