package harness.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record FunctionCall(
        Integer index,
        String name,
        Map<String, Object> arguments
) {
}