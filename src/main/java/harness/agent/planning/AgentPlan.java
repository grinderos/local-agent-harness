package harness.agent.planning;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Agent execution plan. File mutations are restricted to the exact workspace-relative
 * paths listed in {@code allowedFileChanges}; an empty list means no file mutations.
 * An empty steps list explicitly means the research phase already fulfilled the request and
 * no execution phase is required.
 */
public record AgentPlan(List<Step> steps, List<String> allowedFileChanges) {

    public static final int MAX_STEPS = 8;
    public static final int MAX_ALLOWED_FILES = 32;
    public static final int MAX_STEP_DESCRIPTION_LENGTH = 2000;
    private static final int MAX_PATH_LENGTH = 512;

    /** Compatibility constructor. A plan without an explicit file scope authorizes no writes. */
    public AgentPlan(List<Step> steps) {
        this(steps, List.of());
    }

    public AgentPlan {
        if (steps == null) {
            throw new IllegalArgumentException("Plan steps must not be null");
        }
        if (steps.size() > MAX_STEPS) {
            throw new IllegalArgumentException("Plan must not contain more than " + MAX_STEPS + " steps");
        }
        steps = List.copyOf(steps);

        Set<Integer> ids = new HashSet<>();
        for (Step step : steps) {
            if (step == null) {
                throw new IllegalArgumentException("Plan step must not be null");
            }
            if (!ids.add(step.id())) {
                throw new IllegalArgumentException("Duplicate plan step id: " + step.id());
            }
        }

        if (allowedFileChanges == null) {
            throw new IllegalArgumentException("Allowed file changes must not be null");
        }
        if (allowedFileChanges.size() > MAX_ALLOWED_FILES) {
            throw new IllegalArgumentException("Plan must not authorize more than " + MAX_ALLOWED_FILES + " files");
        }
        if (steps.isEmpty() && !allowedFileChanges.isEmpty()) {
            throw new IllegalArgumentException("A research-only result cannot authorize file mutations");
        }

        List<String> normalizedPaths = new ArrayList<>(allowedFileChanges.size());
        Set<String> uniquePaths = new HashSet<>();
        for (String path : allowedFileChanges) {
            String normalized = normalizeRelativeFilePath(path);
            if (!uniquePaths.add(normalized)) {
                throw new IllegalArgumentException("Duplicate allowed file path: " + normalized);
            }
            normalizedPaths.add(normalized);
        }
        allowedFileChanges = List.copyOf(normalizedPaths);
    }

    public boolean requiresExecution() {
        return !steps.isEmpty();
    }

    /** Formats the ordered steps and exact file-mutation scope for user approval and Agent context. */
    public String toPromptText() {
        if (!requiresExecution()) {
            return "No execution required: workspace research already fulfilled the request.\n"
                    + "Files allowed to change: none";
        }
        String stepsText = steps.stream()
                .map(step -> step.id() + ". " + step.description())
                .collect(Collectors.joining("\n"));
        String scopeText = allowedFileChanges.isEmpty()
                ? "none (file mutations are not authorized)"
                : allowedFileChanges.stream().map(path -> "- " + path).collect(Collectors.joining("\n"));
        return stepsText + "\n\nFiles allowed to change:\n" + scopeText;
    }

    private static String normalizeRelativeFilePath(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Allowed file path must not be empty");
        }
        String path = value.trim().replace('\\', '/');
        if (path.length() > MAX_PATH_LENGTH) {
            throw new IllegalArgumentException("Allowed file path must not exceed " + MAX_PATH_LENGTH + " characters");
        }
        if (path.startsWith("/") || path.matches("^[A-Za-z]:.*") || path.contains(":")) {
            throw new IllegalArgumentException("Allowed file path must be workspace-relative: " + value);
        }
        if (path.contains("*") || path.contains("?")) {
            throw new IllegalArgumentException("Wildcard paths are not allowed in the file-change scope: " + value);
        }

        String[] segments = path.split("/", -1);
        for (String segment : segments) {
            if (segment.isBlank() || ".".equals(segment) || "..".equals(segment)) {
                throw new IllegalArgumentException("Allowed file path must not contain empty, '.' or '..' segments: " + value);
            }
            if (".git".equalsIgnoreCase(segment)) {
                throw new IllegalArgumentException("Git metadata cannot be included in the file-change scope: " + value);
            }
        }
        return String.join("/", segments);
    }

    public record Step(int id, String description) {

        public Step {
            if (id <= 0) {
                throw new IllegalArgumentException("Step id must be positive");
            }
            if (description == null || description.isBlank()) {
                throw new IllegalArgumentException("Plan step description must not be empty");
            }
            description = description.trim();
            if (description.length() > MAX_STEP_DESCRIPTION_LENGTH) {
                throw new IllegalArgumentException(
                        "Plan step description must not exceed " + MAX_STEP_DESCRIPTION_LENGTH + " characters");
            }
        }
    }
}
