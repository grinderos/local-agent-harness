package harness.api;

import harness.cancellation.CancellationToken;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

/** Shared cancellation-aware adapter for JDK HttpClient requests. */
final class CancellableHttp {

    private CancellableHttp() {
    }

    static <T> HttpResponse<T> send(
            HttpClient client,
            HttpRequest request,
            HttpResponse.BodyHandler<T> bodyHandler,
            CancellationToken cancellationToken,
            String providerName
    ) throws IOException {
        Objects.requireNonNull(cancellationToken, "Cancellation token must not be null");
        cancellationToken.throwIfCancellationRequested();

        CompletableFuture<HttpResponse<T>> responseFuture = client.sendAsync(request, bodyHandler);
        try (CancellationToken.Registration ignored = cancellationToken.onCancellation(
                () -> responseFuture.cancel(true))) {
            try {
                HttpResponse<T> response = responseFuture.get();
                cancellationToken.throwIfCancellationRequested();
                return response;
            } catch (CancellationException exception) {
                cancellationToken.throwIfCancellationRequested();
                throw new IOException(providerName + " HTTP request was cancelled unexpectedly", exception);
            } catch (InterruptedException exception) {
                responseFuture.cancel(true);
                Thread.currentThread().interrupt();
                cancellationToken.throwIfCancellationRequested();
                throw new IOException(providerName + " request thread was interrupted", exception);
            } catch (ExecutionException exception) {
                // JDK HttpClient may surface future cancellation as an IOException
                // wrapped by ExecutionException rather than CancellationException.
                cancellationToken.throwIfCancellationRequested();
                Throwable cause = exception.getCause();
                if (cause instanceof IOException ioException) {
                    throw ioException;
                }
                if (cause instanceof RuntimeException runtimeException) {
                    throw runtimeException;
                }
                throw new IOException(providerName + " request failed", cause);
            }
        }
    }
}
