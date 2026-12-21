package harness.cancellation;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CancellationTokenTest {

    @Test
    void shouldInvokeRegisteredCallbacksExactlyOnce() {
        CancellationToken token = new CancellationToken();
        AtomicInteger calls = new AtomicInteger();
        token.onCancellation(calls::incrementAndGet);

        assertTrue(token.cancel("stop"));
        assertFalse(token.cancel("second request"));
        assertEquals(1, calls.get());
        assertEquals("stop", token.cancellationReason());
    }

    @Test
    void shouldInvokeCallbackImmediatelyWhenAlreadyCancelled() {
        CancellationToken token = new CancellationToken();
        token.cancel("already stopped");
        AtomicInteger calls = new AtomicInteger();

        token.onCancellation(calls::incrementAndGet);

        assertEquals(1, calls.get());
    }

    @Test
    void shouldRemoveCallbackWhenRegistrationIsClosed() {
        CancellationToken token = new CancellationToken();
        AtomicInteger calls = new AtomicInteger();
        CancellationToken.Registration registration = token.onCancellation(calls::incrementAndGet);

        registration.close();
        token.cancel();

        assertEquals(0, calls.get());
    }

    @Test
    void nonCancellableTokenShouldIgnoreCancellation() {
        CancellationToken token = CancellationToken.none();

        assertFalse(token.cancel());
        assertFalse(token.isCancellationRequested());
        token.throwIfCancellationRequested();
    }

    @Test
    void shouldThrowCancellationExceptionWithOriginalReason() {
        CancellationToken token = new CancellationToken();
        token.cancel("requested by user");

        TaskCancelledException exception = assertThrows(
                TaskCancelledException.class, token::throwIfCancellationRequested);
        assertEquals("requested by user", exception.getMessage());
    }
}
