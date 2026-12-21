package harness.api;

import harness.cancellation.CancellationToken;
import harness.model.ChatRequest;
import harness.model.ChatResponse;

import java.io.IOException;
import java.util.Objects;

/** Common contract for interacting with a language model. */
public interface ChatClient {

    String model();

    ChatResponse chat(ChatRequest request) throws IOException;

    /**
     * Cancellation-aware request contract. Custom clients should override this method
     * when their transport supports aborting an in-flight request.
     */
    default ChatResponse chat(ChatRequest request, CancellationToken cancellationToken) throws IOException {
        Objects.requireNonNull(cancellationToken, "Cancellation token must not be null");
        cancellationToken.throwIfCancellationRequested();
        ChatResponse response = chat(request);
        cancellationToken.throwIfCancellationRequested();
        return response;
    }
}
