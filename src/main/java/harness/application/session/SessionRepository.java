package harness.application.session;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Storage port for conversation sessions. */
public interface SessionRepository {

    ChatSession save(ChatSession session);

    Optional<ChatSession> findById(UUID id);

    /** Returns sessions ordered by most recently updated first. */
    List<ChatSession> findAll();

    boolean deleteById(UUID id);

    /**
     * Deletes every session except the supplied one. The default implementation restores sessions
     * already removed if a later repository operation fails. Persistent repositories may override
     * this method with a single-snapshot implementation.
     */
    default List<ChatSession> deleteAllExcept(UUID retainedSessionId) {
        Objects.requireNonNull(retainedSessionId, "Retained session id must not be null");
        List<ChatSession> deleted = new ArrayList<>();
        try {
            for (ChatSession session : findAll()) {
                if (!session.id().equals(retainedSessionId) && deleteById(session.id())) {
                    deleted.add(session);
                }
            }
            return List.copyOf(deleted);
        } catch (RuntimeException deletionFailure) {
            for (ChatSession session : deleted) {
                try {
                    save(session);
                } catch (RuntimeException restoreFailure) {
                    deletionFailure.addSuppressed(restoreFailure);
                }
            }
            throw deletionFailure;
        }
    }
}
