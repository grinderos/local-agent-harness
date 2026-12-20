package harness.tools.building;

import harness.application.approval.ApprovalHandler;
import harness.application.approval.ApprovalRequest;
import harness.cancellation.CancellationToken;
import harness.execution.CommandExecutor;
import harness.model.FunctionDefinition;
import harness.model.ToolDefinition;
import harness.tools.AgentTool;
import harness.tools.ToolExecutionRejectedException;
import harness.workspace.WorkspacePathResolver;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public class MavenTool implements AgentTool {

    private static final int DEFAULT_TIMEOUT_SECONDS = 300;
    private static final int MAX_TIMEOUT_SECONDS = 600;
    private static final Set<String> ALLOWED_GOALS = Set.of("compile", "test", "package");

    private static final ToolDefinition DEFINITION = new ToolDefinition(
            "function",
            new FunctionDefinition(
                    "maven",
                    "Run a restricted Maven build inside the workspace. "
                            + "Allowed goals: compile, test, package. "
                            + "Optionally run a specific test class or clean before execution. "
                            + "Maximum execution time: 600 seconds. Execution requires explicit user RUN approval. "
                            + "Maven plugins and project build code may execute arbitrary project logic and "
                            + "create or modify workspace files (for example target/); this can happen in PLAN research.",
                    Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "goal", Map.of("type", "string", "enum", List.of("compile", "test", "package"),
                                            "description", "Maven goal"),
                                    "test_class", Map.of("type", "string",
                                            "description", "Optional fully qualified test class name; only valid with goal=test"),
                                    "clean", Map.of("type", "boolean", "default", false,
                                            "description", "Run clean before the selected goal"),
                                    "timeout_seconds", Map.of("type", "integer", "minimum", 1,
                                            "maximum", MAX_TIMEOUT_SECONDS, "default", DEFAULT_TIMEOUT_SECONDS,
                                            "description", "Maximum execution time in seconds")
                            ),
                            "required", List.of("goal")
                    )
            )
    );

    private final WorkspacePathResolver pathResolver;
    private final CommandExecutor commandExecutor;
    private final ApprovalHandler approvalHandler;

    public MavenTool(WorkspacePathResolver pathResolver, CommandExecutor commandExecutor) {
        this(pathResolver, commandExecutor, ApprovalHandler.denyAll());
    }

    public MavenTool(WorkspacePathResolver pathResolver, CommandExecutor commandExecutor,
                     ApprovalHandler approvalHandler) {
        this.pathResolver = Objects.requireNonNull(pathResolver, "Path resolver must not be null");
        this.commandExecutor = Objects.requireNonNull(commandExecutor, "Command executor must not be null");
        this.approvalHandler = Objects.requireNonNull(approvalHandler, "Approval handler must not be null");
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

        String goal = getRequiredString(arguments, "goal");
        if (!ALLOWED_GOALS.contains(goal)) {
            throw new IllegalArgumentException("Unsupported Maven goal: " + goal);
        }
        String testClass = getOptionalString(arguments, "test_class");
        if (testClass != null) {
            if (!"test".equals(goal)) {
                throw new IllegalArgumentException("Argument 'test_class' is only supported with goal 'test'");
            }
            validateTestClass(testClass);
        }

        boolean clean = getBoolean(arguments, "clean");
        int timeoutSeconds = getTimeoutSeconds(arguments);
        List<String> command = buildCommand(goal, testClass, clean);
        Path workingDirectory = pathResolver.getWorkspaceRoot();
        Duration timeout = Duration.ofSeconds(timeoutSeconds);
        ApprovalRequest approvalRequest = ApprovalRequest.runMaven(
                goal, String.join(" ", command), workingDirectory, timeout);
        if (!approvalHandler.requestApproval(approvalRequest)) {
            cancellationToken.throwIfCancellationRequested();
            throw new ToolExecutionRejectedException("Maven execution cancelled by user.");
        }

        cancellationToken.throwIfCancellationRequested();
        try {
            CommandExecutor.Result result = commandExecutor.execute(
                    command, workingDirectory, timeout, cancellationToken);
            cancellationToken.throwIfCancellationRequested();
            return formatResult(result, command, timeoutSeconds);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            cancellationToken.throwIfCancellationRequested();
            throw new IllegalStateException("Maven execution was interrupted", exception);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot execute Maven", exception);
        }
    }

    private List<String> buildCommand(String goal, String testClass, boolean clean) {
        List<String> mavenArguments = new ArrayList<>();
        mavenArguments.add("mvn.cmd");
        mavenArguments.add("-B");
        mavenArguments.add("-ntp");
        mavenArguments.add("-Dstyle.color=never");
        if (testClass != null) {
            mavenArguments.add("-Dtest=" + testClass);
        }
        if (clean) {
            mavenArguments.add("clean");
        }
        mavenArguments.add(goal);
        if (isWindows()) {
            String commandLine = "\"" + String.join(" ", mavenArguments) + "\"";
            return List.of("cmd.exe", "/d", "/s", "/c", commandLine);
        }
        mavenArguments.set(0, "mvn");
        return List.copyOf(mavenArguments);
    }

    private boolean isWindows() {
        return System.getProperty("os.name").toLowerCase().contains("win");
    }

    private String formatResult(CommandExecutor.Result result, List<String> command, int timeoutSeconds) {
        StringBuilder output = new StringBuilder();
        output.append("Maven command finished.").append(System.lineSeparator());
        if (result.timedOut()) {
            output.append("Status: TIMEOUT after ").append(timeoutSeconds).append(" seconds.");
        } else if (result.exitCode() == 0) {
            output.append("Status: BUILD SUCCESS.").append(System.lineSeparator()).append("Exit code: 0.");
        } else {
            output.append("Status: BUILD FAILED.").append(System.lineSeparator())
                    .append("Exit code: ").append(result.exitCode()).append(".");
        }
        output.append(System.lineSeparator()).append(System.lineSeparator())
                .append("Command: ").append(String.join(" ", command))
                .append(System.lineSeparator()).append(System.lineSeparator())
                .append("Process output:").append(System.lineSeparator());
        output.append(result.output().isBlank() ? "(No output)" : result.output());
        return output.toString();
    }

    private String getRequiredString(Map<String, Object> arguments, String name) {
        Object value = arguments == null ? null : arguments.get(name);
        if (!(value instanceof String stringValue) || stringValue.isBlank()) {
            throw new IllegalArgumentException("Tool argument '" + name + "' must be a non-empty string");
        }
        return stringValue;
    }

    private String getOptionalString(Map<String, Object> arguments, String name) {
        Object value = arguments == null ? null : arguments.get(name);
        if (value == null) {
            return null;
        }
        if (!(value instanceof String stringValue) || stringValue.isBlank()) {
            throw new IllegalArgumentException("Tool argument '" + name + "' must be a non-empty string");
        }
        return stringValue;
    }

    private boolean getBoolean(Map<String, Object> arguments, String name) {
        Object value = arguments == null ? null : arguments.get(name);
        if (value == null) {
            return false;
        }
        if (!(value instanceof Boolean booleanValue)) {
            throw new IllegalArgumentException("Tool argument '" + name + "' must be boolean");
        }
        return booleanValue;
    }

    private int getTimeoutSeconds(Map<String, Object> arguments) {
        Object value = arguments == null ? null : arguments.get("timeout_seconds");
        if (value == null) {
            return DEFAULT_TIMEOUT_SECONDS;
        }
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException("Argument 'timeout_seconds' must be an integer");
        }
        double numericValue = number.doubleValue();
        if (!Double.isFinite(numericValue) || numericValue != Math.floor(numericValue)
                || numericValue < 1 || numericValue > MAX_TIMEOUT_SECONDS) {
            throw new IllegalArgumentException(
                    "Argument 'timeout_seconds' must be between 1 and " + MAX_TIMEOUT_SECONDS);
        }
        return number.intValue();
    }

    private void validateTestClass(String testClass) {
        String classNamePattern = "[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*";
        if (!testClass.matches(classNamePattern)) {
            throw new IllegalArgumentException("Invalid test class name: " + testClass);
        }
    }
}
