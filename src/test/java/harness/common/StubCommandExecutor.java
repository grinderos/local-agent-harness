package harness.common;

import harness.execution.CommandExecutor;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

public class StubCommandExecutor implements CommandExecutor {

    private List<String> command;
    private Path workingDirectory;
    private Duration timeout;
    private int calls;
    private CommandExecutor.Result result;

    public StubCommandExecutor(String resultOutput) {
        this.result = new CommandExecutor.Result(0, resultOutput, false, false);
    }

    @Override
    public CommandExecutor.Result execute(List<String> command, Path workingDirectory, Duration timeout) {

        this.command = List.copyOf(command);
        this.workingDirectory = workingDirectory;
        this.timeout = timeout;
        this.calls++;

        return result;
    }

    public Result getResult() {
        return result;
    }

    public void setResult(Result result) {
        this.result = result;
    }

    public List<String> getCommand() {
        return command;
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