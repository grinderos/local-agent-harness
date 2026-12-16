package harness.tools.git;

import harness.cancellation.CancellationToken;
import harness.execution.CommandExecutor;
import harness.model.FunctionDefinition;
import harness.model.ToolDefinition;
import harness.tools.AgentTool;
import harness.workspace.WorkspacePathResolver;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class GitStatusTool implements AgentTool {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final List<String> COMMAND = List.of(
            "git", "status", "--porcelain=v1", "--branch", "--untracked-files=all");
    private static final ToolDefinition DEFINITION = new ToolDefinition(
            "function",
            new FunctionDefinition(
                    "git_status",
                    "Get the current Git branch and working tree status. Includes modified, staged, deleted and untracked files.",
                    Map.of("type", "object", "properties", Map.of(), "additionalProperties", false)
            )
    );

    private final WorkspacePathResolver pathResolver;
    private final CommandExecutor commandExecutor;

    public GitStatusTool(WorkspacePathResolver pathResolver, CommandExecutor commandExecutor) {
        this.pathResolver = Objects.requireNonNull(pathResolver);
        this.commandExecutor = Objects.requireNonNull(commandExecutor);
    }

    @Override
    public ToolDefinition definition() {
        return DEFINITION;
    }

    @Override
    public String execute(Map<String, Object> arguments) {
        return execute(arguments, CancellationToken.none());
    }

    @Override
    public String execute(Map<String, Object> arguments, CancellationToken cancellationToken) {
        Objects.requireNonNull(cancellationToken, "Cancellation token must not be null");
        cancellationToken.throwIfCancellationRequested();
        if (arguments != null && !arguments.isEmpty()) {
            throw new IllegalArgumentException("git_status does not accept arguments");
        }
        Path workingDirectory = pathResolver.getWorkspaceRoot();
        try {
            CommandExecutor.Result result = commandExecutor.execute(
                    COMMAND, workingDirectory, TIMEOUT, cancellationToken);
            cancellationToken.throwIfCancellationRequested();
            return formatResult(result);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            cancellationToken.throwIfCancellationRequested();
            throw new IllegalStateException("Git status execution was interrupted", exception);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot execute git status", exception);
        }
    }

    private String formatResult(CommandExecutor.Result result) {
        StringBuilder output = new StringBuilder();
        output.append("Git status finished.").append(System.lineSeparator());
        if (result.timedOut()) {
            output.append("Status: TIMEOUT after ").append(TIMEOUT.toSeconds()).append(" seconds.");
        } else if (result.exitCode() == 0) {
            output.append("Status: SUCCESS.").append(System.lineSeparator()).append("Exit code: 0.");
        } else {
            output.append("Status: FAILED.").append(System.lineSeparator())
                    .append("Exit code: ").append(result.exitCode()).append(".");
        }
        output.append(System.lineSeparator()).append(System.lineSeparator())
                .append("Command: ").append(String.join(" ", COMMAND))
                .append(System.lineSeparator()).append(System.lineSeparator())
                .append("Working tree status:").append(System.lineSeparator());
        output.append(result.output().isBlank() ? "(No output)" : result.output());
        if (result.outputTruncated()) {
            output.append(System.lineSeparator()).append("[Output was truncated]");
        }
        return output.toString();
    }
}
