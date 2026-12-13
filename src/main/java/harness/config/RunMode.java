package harness.config;

import java.util.Locale;

public enum RunMode {

    CHAT,
    PLAN,
    AGENT;

    public static RunMode from(String value) {
        if (value == null || value.isBlank()) {
            return CHAT;
        }

        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "chat" -> CHAT;
            case "plan" -> PLAN;
            case "agent", "planned-agent" -> AGENT;
            default -> throw new IllegalArgumentException("Unsupported run mode: " + value);
        };
    }
}
