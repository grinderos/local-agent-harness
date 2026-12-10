package harness.api;

import harness.model.ChatRequest;
import harness.model.ChatResponse;

import java.io.IOException;

/**
 * Общий контракт взаимодействия Harness с языковой моделью.
 */
public interface ChatClient {

    String model();

    ChatResponse chat(ChatRequest request) throws IOException;
}
