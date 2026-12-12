package harness.agent.planning;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public record AgentPlan(List<Step> steps) {

    public static final int MAX_STEPS = 8;

    public AgentPlan {
        if (steps == null || steps.isEmpty()) {
            throw new IllegalArgumentException("Plan must contain at least one step");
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
    }

    /**
     * Форматирует план для передачи Agent в контексте задачи.
     */
    public String toPromptText() {
        return steps.stream()
                .map(step -> step.id() + ". " + step.description())
                .collect(Collectors.joining("\n"));
    }

    public record Step(int id, String description) {

        public Step {
            if (id <= 0) {
                throw new IllegalArgumentException("Step id must be positive");
            }

            if (description == null || description.isBlank()) {
                throw new IllegalArgumentException("Step description must not be empty");
            }

            description = description.trim();

            if (description.length() > 500) {
                throw new IllegalArgumentException("Step description must not exceed 500 characters");
            }
        }
    }
}
