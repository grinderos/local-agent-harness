package harness.model;

public record ToolDefinition(
        String type,
        FunctionDefinition function
) {

    @Override
    public String toString() {
        return "ToolDefinition{" +
               "type='" + type + '\'' +
               ", function=" + function +
               '}';
    }
}