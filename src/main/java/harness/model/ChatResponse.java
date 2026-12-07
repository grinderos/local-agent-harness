package harness.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ChatResponse(
        String model,
        ChatMessage message,
        Boolean done
) {
}