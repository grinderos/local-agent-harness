package harness.model;

import java.util.Map;

public record FunctionDefinition(
        String name,
        String description,
        Map<String, Object> parameters
) {

    @Override
    public String toString() {
        return "FunctionDefinition{" +
               "name='" + name + '\'' +
               ", description='" + description + '\'' +
               '}';
    }
}