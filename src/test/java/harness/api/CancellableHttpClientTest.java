package harness.api;

import harness.cancellation.CancellationToken;
import harness.cancellation.TaskCancelledException;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CancellableHttpClientTest {

    @Test
    void shouldCancelInFlightOllamaHttpRequest() throws Exception {
        assertCancellation((endpoint) -> new OllamaClient(endpoint, "test-model",
                Duration.ofSeconds(2), Duration.ofMinutes(1)));
    }

    @Test
    void shouldCancelInFlightPolyStrataHttpRequest() throws Exception {
        assertCancellation((endpoint) -> new PolyStrataClient(endpoint, null, "test-model",
                Duration.ofSeconds(2), Duration.ofMinutes(1)));
    }

    private void assertCancellation(Function<URI, ChatClient> clientFactory) throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            CompletableFuture<Void> requestAccepted = new CompletableFuture<>();
            Thread serverThread = Thread.ofVirtual().name("test-stalled-http-server").start(() -> {
                try (Socket socket = server.accept();
                     BufferedReader reader = new BufferedReader(new InputStreamReader(
                             socket.getInputStream(), StandardCharsets.US_ASCII))) {
                    String line;
                    while ((line = reader.readLine()) != null && !line.isEmpty()) {
                        // Consume request headers; deliberately do not send a response.
                    }
                    requestAccepted.complete(null);
                    while (socket.getInputStream().read() != -1) {
                        // Wait until the HTTP client closes the connection after cancellation.
                    }
                } catch (IOException exception) {
                    requestAccepted.completeExceptionally(exception);
                }
            });

            URI endpoint = URI.create("http://127.0.0.1:" + server.getLocalPort() + "/v1/chat/completions");
            ChatClient client = clientFactory.apply(endpoint);
            CancellationToken token = new CancellationToken();
            ChatRequest request = new ChatRequest("test-model", List.of(ChatMessage.user("hello")), false, List.of());
            CompletableFuture<Void> invocation = CompletableFuture.runAsync(() -> {
                try {
                    client.chat(request, token);
                    throw new AssertionError("Expected the in-flight request to be cancelled");
                } catch (IOException exception) {
                    throw new java.util.concurrent.CompletionException(exception);
                }
            });

            requestAccepted.get(5, TimeUnit.SECONDS);
            assertTrue(token.cancel("cancel HTTP request"));
            ExecutionException failure = assertThrows(ExecutionException.class,
                    () -> invocation.get(5, TimeUnit.SECONDS));
            assertInstanceOf(TaskCancelledException.class, unwrap(failure));
            serverThread.join(2_000);
        }
    }

    private Throwable unwrap(ExecutionException exception) {
        Throwable cause = exception.getCause();
        if (cause instanceof java.util.concurrent.CompletionException completion && completion.getCause() != null) {
            return completion.getCause();
        }
        return cause;
    }
}
