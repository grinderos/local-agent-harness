package harness.agent.context;

import com.fasterxml.jackson.databind.ObjectMapper;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ContextManagerSerializedSizeTest {

    @Test
    void shouldExposeSameSerializedCharacterCountUsedByContextValidation() throws Exception {
        ChatRequest request = new ChatRequest("test-model", List.of(
                ChatMessage.user("Русский текст, Java code, JSON: {\"enabled\":true}")
        ), false, List.of());

        int expected = new ObjectMapper().writeValueAsString(request).length();

        assertEquals(expected, ContextManager.serializedSizeInChars(request));
    }
}
