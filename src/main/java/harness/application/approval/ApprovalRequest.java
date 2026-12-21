package harness.application.approval;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Immutable, frontend-independent description of an operation awaiting approval. */
public record ApprovalRequest(
        ApprovalType type,
        String summary,
        Map<String, String> details
) {

    private static final String MAVEN_SIDE_EFFECT_WARNING = "Maven plugins and project build code may execute "
            + "arbitrary project logic and create or modify files inside the workspace (for example target/).";

    public ApprovalRequest {
        Objects.requireNonNull(type, "Approval type must not be null");
        if (summary == null || summary.isBlank()) {
            throw new IllegalArgumentException("Approval summary must not be empty");
        }
        summary = summary.trim();
        Objects.requireNonNull(details, "Approval details must not be null");

        Map<String, String> copy = new LinkedHashMap<>();
        details.forEach((key, value) -> {
            if (key == null || key.isBlank()) {
                throw new IllegalArgumentException("Approval detail key must not be empty");
            }
            Objects.requireNonNull(value, "Approval detail value must not be null");
            copy.put(key.trim(), value);
        });
        details = Collections.unmodifiableMap(copy);
    }

    public static ApprovalRequest deleteFile(String relativePath) {
        requireText(relativePath, "Relative file path");
        return new ApprovalRequest(
                ApprovalType.DELETE_FILE,
                "Delete a file from the workspace",
                Map.of("path", relativePath)
        );
    }

    public static ApprovalRequest runMaven(String goal, String command, Path workingDirectory, Duration timeout) {
        requireText(goal, "Maven goal");
        requireText(command, "Maven command");
        Objects.requireNonNull(workingDirectory, "Working directory must not be null");
        Objects.requireNonNull(timeout, "Maven timeout must not be null");
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("Maven timeout must be greater than zero");
        }

        return new ApprovalRequest(
                ApprovalType.RUN_MAVEN,
                "Run a Maven build; build plugins may execute project code and modify workspace files",
                Map.of(
                        "goal", goal,
                        "command", command,
                        "workingDirectory", workingDirectory.toString(),
                        "timeout", timeout.toSeconds() + " seconds",
                        "sideEffectsWarning", MAVEN_SIDE_EFFECT_WARNING
                )
        );
    }

    /** Requests explicit approval to add validated workspace-relative files to the active Agent scope. */
    public static ApprovalRequest extendFileScope(
            List<String> additionalPaths,
            String reason,
            int currentScopeCount,
            int maximumScopeCount
    ) {
        Objects.requireNonNull(additionalPaths, "Additional paths must not be null");
        if (additionalPaths.isEmpty() || additionalPaths.stream().anyMatch(path -> path == null || path.isBlank())) {
            throw new IllegalArgumentException("At least one non-empty additional path is required");
        }
        requireText(reason, "Scope extension reason");
        if (currentScopeCount < 0 || maximumScopeCount <= 0 || currentScopeCount > maximumScopeCount
                || additionalPaths.size() > maximumScopeCount - currentScopeCount) {
            throw new IllegalArgumentException("Scope extension exceeds the configured file limit");
        }

        String renderedPaths = additionalPaths.stream()
                .map(path -> "- " + path)
                .collect(java.util.stream.Collectors.joining(System.lineSeparator()));
        return new ApprovalRequest(
                ApprovalType.EXTEND_FILE_SCOPE,
                "Allow the Agent to modify additional workspace files",
                Map.of(
                        "paths", renderedPaths,
                        "reason", reason.trim(),
                        "currentFileCount", Integer.toString(currentScopeCount),
                        "additionalFileCount", Integer.toString(additionalPaths.size()),
                        "maximumFileCount", Integer.toString(maximumScopeCount),
                        "warning", "This approval only expands the active file scope; it does not modify files by itself."
                )
        );
    }

    /** Reserved for the TaskManager flow; plan approval is wired in the planning stage. */
    public static ApprovalRequest executePlan(String task, String plan) {
        requireText(task, "Task description");
        requireText(plan, "Plan description");
        return new ApprovalRequest(
                ApprovalType.EXECUTE_PLAN,
                "Approve the implementation plan before changing files",
                Map.of("task", task, "plan", plan)
        );
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be empty");
        }
    }
}
