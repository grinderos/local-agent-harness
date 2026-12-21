package harness.api;

import harness.config.ModelSettings;

/** Resolves a reusable ChatClient for a model configuration. */
@FunctionalInterface
public interface ChatClientProvider {

    ChatClient getClient(ModelSettings settings);
}
