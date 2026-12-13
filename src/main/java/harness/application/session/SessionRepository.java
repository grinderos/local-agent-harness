package harness.application.session;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage port for conversation sessions. */
public interface SessionRepository {

    ChatSession save(ChatSession session);

    Optional<ChatSession> findById(UUID id);

    /** Returns sessions ordered by most recently updated first. */
    List<ChatSession> findAll();

    boolean deleteById(UUID id);
}
