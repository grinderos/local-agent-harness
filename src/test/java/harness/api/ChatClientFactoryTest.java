package harness.api;

import harness.config.ModelProvider;
import harness.config.ModelSettings;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class ChatClientFactoryTest {

    @Test
    void shouldCreatePolyStrataClientUsingConfiguredModelAndResolveApiKeyByEnvironmentName() {
        AtomicReference<String> requestedEnvironmentVariable = new AtomicReference<>();
        ChatClientFactory factory = new ChatClientFactory(name -> {
            requestedEnvironmentVariable.set(name);
            return "test-secret";
        });

        ModelSettings settings = new ModelSettings(
                ModelProvider.POLYSTRATA,
                URI.create("http://127.0.0.1:9000/v1/chat/completions"),
                "custom-polystrata-model",
                "TEST_POLYSTRATA_KEY",
                Duration.ofSeconds(3),
                Duration.ofSeconds(30)
        );

        ChatClient client = factory.create(settings);

        assertInstanceOf(PolyStrataClient.class, client);
        assertEquals("custom-polystrata-model", client.model());
        assertEquals("TEST_POLYSTRATA_KEY", requestedEnvironmentVariable.get());
    }

    @Test
    void shouldCreateOllamaClientWithoutLookingUpAnApiKey() {
        ChatClientFactory factory = new ChatClientFactory(name -> {
            throw new AssertionError("Ollama must not request an API key");
        });

        ModelSettings settings = new ModelSettings(
                ModelProvider.OLLAMA,
                URI.create("http://localhost:11434/api/chat"),
                "custom-ollama-model",
                null,
                Duration.ofSeconds(3),
                Duration.ofSeconds(30)
        );

        ChatClient client = factory.create(settings);

        assertInstanceOf(OllamaClient.class, client);
        assertEquals("custom-ollama-model", client.model());
    }
}
