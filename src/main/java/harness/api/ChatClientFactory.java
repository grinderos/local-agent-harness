package harness.api;

import harness.config.ModelProvider;
import harness.config.ModelSettings;

import java.util.Objects;
import java.util.function.Function;

/** Creates a provider-specific ChatClient from non-secret model settings. */
public class ChatClientFactory implements ChatClientProvider {

    private final Function<String, String> environmentLookup;

    public ChatClientFactory() {
        this(System::getenv);
    }

    /** Constructor intended for deterministic tests and custom application bootstrapping. */
    public ChatClientFactory(Function<String, String> environmentLookup) {
        this.environmentLookup = Objects.requireNonNull(environmentLookup, "Environment lookup must not be null");
    }

    public ChatClient create(ModelSettings settings) {
        Objects.requireNonNull(settings, "Model settings must not be null");

        return switch (settings.provider()) {
            case OLLAMA -> new OllamaClient(
                    settings.endpoint(),
                    settings.model(),
                    settings.connectTimeout(),
                    settings.requestTimeout()
            );
            case POLYSTRATA -> new PolyStrataClient(
                    settings.endpoint(),
                    resolveApiKey(settings),
                    settings.model(),
                    settings.connectTimeout(),
                    settings.requestTimeout()
            );
        };
    }

    @Override
    public ChatClient getClient(ModelSettings settings) {
        return create(settings);
    }

    private String resolveApiKey(ModelSettings settings) {
        String environmentVariable = settings.apiKeyEnvironmentVariable();
        if (environmentVariable == null) {
            return null;
        }

        String value = environmentLookup.apply(environmentVariable);
        return value == null || value.isBlank() ? null : value;
    }
}
