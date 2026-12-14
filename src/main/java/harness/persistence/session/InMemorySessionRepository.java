package harness.persistence.session;

import harness.application.session.ChatSession;
import harness.application.session.SessionRepository;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * In-memory SessionRepository used until persistent storage is introduced.
 */
public class InMemorySessionRepository implements SessionRepository {

    private final Map<UUID, ChatSession> sessions = new LinkedHashMap<>();
    private final Map<UUID, Long> saveOrder = new HashMap<>();
    private long nextSaveOrder;

    @Override
    public synchronized ChatSession save(ChatSession session) {
        Objects.requireNonNull(session, "Session must not be null");
        sessions.put(session.id(), session);
        saveOrder.put(session.id(), ++nextSaveOrder);
        return session;
    }

    @Override
    public synchronized Optional<ChatSession> findById(UUID id) {
        Objects.requireNonNull(id, "Session id must not be null");
        return Optional.ofNullable(sessions.get(id));
    }

    /**
     * Returns the most recently updated session snapshots first; save order breaks timestamp ties.
     */
    @Override
    public synchronized List<ChatSession> findAll() {
        List<ChatSession> result = new ArrayList<>(sessions.values());
        result.sort(Comparator.comparing(ChatSession::updatedAt).reversed()
                .thenComparing(Comparator.comparingLong(
                        (ChatSession session) -> saveOrder.get(session.id())
                ).reversed()));
        return List.copyOf(result);
    }

    @Override
    public synchronized boolean deleteById(UUID id) {
        Objects.requireNonNull(id, "Session id must not be null");
        saveOrder.remove(id);
        return sessions.remove(id) != null;
    }
}
