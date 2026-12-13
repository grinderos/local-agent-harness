package harness.persistence.session;

import harness.application.session.ChatSession;
import harness.application.session.SessionRepository;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** In-memory SessionRepository used until persistent storage is introduced. */
public class InMemorySessionRepository implements SessionRepository {

    private final Map<UUID, ChatSession> sessions = new LinkedHashMap<>();

    @Override
    public synchronized ChatSession save(ChatSession session) {
        Objects.requireNonNull(session, "Session must not be null");
        sessions.put(session.id(), session);
        return session;
    }

    @Override
    public synchronized Optional<ChatSession> findById(UUID id) {
        Objects.requireNonNull(id, "Session id must not be null");
        return Optional.ofNullable(sessions.get(id));
    }

    @Override
    public synchronized List<ChatSession> findAll() {
        List<ChatSession> result = new ArrayList<>(sessions.values());
        result.sort(Comparator.comparing(ChatSession::updatedAt).reversed());
        return List.copyOf(result);
    }

    @Override
    public synchronized boolean deleteById(UUID id) {
        Objects.requireNonNull(id, "Session id must not be null");
        return sessions.remove(id) != null;
    }
}
