package harness.tools.git;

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
            "git",
            "status",
            "--porcelain=v1",
            "--branch",
            "--untracked-files=all"
    );

    private static final ToolDefinition DEFINITION =
            new ToolDefinition(
                    "function",
                    new FunctionDefinition(
                            "git_status",
                            "Get the current Git branch and working tree status. " +
                            "Includes modified, staged, deleted and untracked files.",
                            Map.of(
                                    "type", "object",
                                    "properties", Map.of(),
                                    "additionalProperties", false
                            )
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
        if (arguments != null && !arguments.isEmpty()) {
            throw new IllegalArgumentException("git_status does not accept arguments");
        }
        Path workingDirectory = pathResolver.getWorkspaceRoot();

        try {
            CommandExecutor.Result result = commandExecutor.execute(COMMAND, workingDirectory, TIMEOUT);
            return formatResult(result);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Git status execution was interrupted", e);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot execute git status", e);
        }
    }

    private String formatResult(CommandExecutor.Result result) {

        StringBuilder output = new StringBuilder();

        output.append("Git status finished.")
                .append(System.lineSeparator());

        if (result.timedOut()) {
            output.append("Status: TIMEOUT after ")
                    .append(TIMEOUT.toSeconds())
                    .append(" seconds.");

        } else if (result.exitCode() == 0) {
            output.append("Status: SUCCESS.")
                    .append(System.lineSeparator())
                    .append("Exit code: 0.");

        } else {
            output.append("Status: FAILED.")
                    .append(System.lineSeparator())
                    .append("Exit code: ")
                    .append(result.exitCode())
                    .append(".");
        }

        output.append(System.lineSeparator())
                .append(System.lineSeparator())
                .append("Command: ")
                .append(String.join(" ", COMMAND))
                .append(System.lineSeparator())
                .append(System.lineSeparator())
                .append("Working tree status:")
                .append(System.lineSeparator());

        if (result.output().isBlank()) {
            output.append("(No output)");
        } else {
            output.append(result.output());
        }

        if (result.outputTruncated()) {
            output.append(System.lineSeparator())
                    .append("[Output was truncated]");
        }

        return output.toString();
    }
}
