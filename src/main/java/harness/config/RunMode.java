package harness.config;

public enum RunMode {

    CHAT,
    AGENT,
    PLANNED_AGENT;

    public static RunMode from(String value) {
        if (value == null || value.isBlank()) {
            return CHAT;
        }

        return switch (value.trim().toLowerCase()) {
            case "chat" -> CHAT;
            case "agent" -> AGENT;
            case "planned-agent" -> PLANNED_AGENT;
            default -> throw new IllegalArgumentException("Unsupported run mode: " + value);
        };
    }
}
