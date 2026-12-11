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

public class GitDiffTool implements AgentTool {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private static final List<String> UNSTAGED_COMMAND = List.of(
            "git",
            "diff",
            "--no-ext-diff",
            "--no-textconv",
            "--no-color",
            "--"
    );

    private static final List<String> STAGED_COMMAND = List.of(
            "git",
            "diff",
            "--cached",
            "--no-ext-diff",
            "--no-textconv",
            "--no-color",
            "--"
    );

    private static final ToolDefinition DEFINITION =
            new ToolDefinition(
                    "function",
                    new FunctionDefinition(
                            "git_diff",
                            "Get Git diffs for both unstaged and staged changes. " +
                            "Untracked files are not included.",
                            Map.of(
                                    "type", "object",
                                    "properties", Map.of(),
                                    "additionalProperties", false
                            )
                    )
            );

    private final WorkspacePathResolver pathResolver;
    private final CommandExecutor commandExecutor;

    public GitDiffTool(WorkspacePathResolver pathResolver, CommandExecutor commandExecutor) {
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
            throw new IllegalArgumentException("git_diff does not accept arguments");
        }

        Path workingDirectory = pathResolver.getWorkspaceRoot();

        try {
            CommandExecutor.Result unstagedResult = commandExecutor.execute(UNSTAGED_COMMAND, workingDirectory, TIMEOUT);
            CommandExecutor.Result stagedResult = commandExecutor.execute(STAGED_COMMAND, workingDirectory, TIMEOUT);

            return formatResult(unstagedResult, stagedResult);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();

            throw new IllegalStateException("Git diff execution was interrupted", e);

        } catch (IOException e) {
            throw new UncheckedIOException("Cannot execute git diff", e);
        }
    }

    private String formatResult(CommandExecutor.Result unstagedResult, CommandExecutor.Result stagedResult) {
        StringBuilder output = new StringBuilder();

        output.append("Git diff finished.")
                .append(System.lineSeparator())
                .append(System.lineSeparator());

        appendSection(output, "UNSTAGED CHANGES", UNSTAGED_COMMAND, unstagedResult);

        output.append(System.lineSeparator());

        appendSection(output, "STAGED CHANGES", STAGED_COMMAND, stagedResult);

        output.append(System.lineSeparator())
                .append("Note: Untracked files are not included in Git diff. ")
                .append("Use git_status to find them and read_file to inspect their contents.");

        return output.toString();
    }

    private void appendSection(StringBuilder output, String sectionName, List<String> command, CommandExecutor.Result result) {
        output.append("===== ")
                .append(sectionName)
                .append(" =====")
                .append(System.lineSeparator());

        if (result.timedOut()) {
            output.append("Status: TIMEOUT after ")
                    .append(TIMEOUT.toSeconds())
                    .append(" seconds.")
                    .append(System.lineSeparator());

        } else if (result.exitCode() == 0) {
            output.append("Status: SUCCESS.")
                    .append(System.lineSeparator());

        } else {
            output.append("Status: FAILED.")
                    .append(System.lineSeparator())
                    .append("Exit code: ")
                    .append(result.exitCode())
                    .append(".")
                    .append(System.lineSeparator());
        }

        output.append("Command: ")
                .append(String.join(" ", command))
                .append(System.lineSeparator())
                .append(System.lineSeparator());

        if (result.output().isBlank()) {
            output.append("(No changes)")
                    .append(System.lineSeparator());
        } else {
            output.append(result.output())
                    .append(System.lineSeparator());
        }

        if (result.outputTruncated()) {
            output.append("[Output was truncated]")
                    .append(System.lineSeparator());
        }
    }
}
