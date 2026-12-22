package harness.persistence.session;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import harness.agent.planning.AgentPlan;
import harness.application.session.ChatSession;
import harness.application.session.SessionPlanState;
import harness.application.session.SessionRepository;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.model.ChatMessage;

import java.io.IOException;
import java.net.URI;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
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
 * JSON-backed session storage.
 *
 * <p>The file is a versioned snapshot intended for one application process. Writes are staged
 * in the same directory and moved over the previous file only after serialization succeeds.
 * A malformed or unsupported store is rejected rather than silently replaced with an empty store.</p>
 */
public final class JsonSessionRepository implements SessionRepository {

    public static final int CURRENT_SCHEMA_VERSION = 1;

    private final Path storageFile;
    private final ObjectMapper objectMapper;
    private final Map<UUID, ChatSession> sessions = new LinkedHashMap<>();
    private final Map<UUID, Long> saveOrder = new HashMap<>();
    private long nextSaveOrder;

    public JsonSessionRepository(Path storageFile) {
        this.storageFile = Objects.requireNonNull(storageFile, "Session storage file must not be null")
                .toAbsolutePath()
                .normalize();
        this.objectMapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
        load();
    }

    @Override
    public synchronized ChatSession save(ChatSession session) {
        Objects.requireNonNull(session, "Session must not be null");

        UUID sessionId = session.id();
        ChatSession previousSession = sessions.get(sessionId);
        Long previousSaveOrder = saveOrder.get(sessionId);
        long previousNextSaveOrder = nextSaveOrder;

        sessions.put(sessionId, session);
        saveOrder.put(sessionId, ++nextSaveOrder);
        try {
            persist();
            return session;
        } catch (RuntimeException exception) {
            restore(sessionId, previousSession, previousSaveOrder, previousNextSaveOrder);
            throw exception;
        }
    }

    @Override
    public synchronized Optional<ChatSession> findById(UUID id) {
        Objects.requireNonNull(id, "Session id must not be null");
        return Optional.ofNullable(sessions.get(id));
    }

    /** Returns the most recently updated session snapshots first; save order breaks timestamp ties. */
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
        ChatSession removedSession = sessions.remove(id);
        if (removedSession == null) {
            return false;
        }
        Long removedSaveOrder = saveOrder.remove(id);
        long previousNextSaveOrder = nextSaveOrder;
        try {
            persist();
            return true;
        } catch (RuntimeException exception) {
            sessions.put(id, removedSession);
            saveOrder.put(id, removedSaveOrder);
            nextSaveOrder = previousNextSaveOrder;
            throw exception;
        }
    }

    private void load() {
        if (Files.notExists(storageFile)) {
            return;
        }
        if (!Files.exists(storageFile)) {
            throw new SessionPersistenceException("Cannot determine whether session storage exists: " + storageFile);
        }
        if (!Files.isRegularFile(storageFile)) {
            throw new SessionPersistenceException(
                    "Session storage path is not a regular file: " + storageFile);
        }

        try {
            StoreDocument document = objectMapper.readValue(storageFile.toFile(), StoreDocument.class);
            if (document == null) {
                throw new SessionPersistenceException("Session storage file is empty: " + storageFile);
            }
            if (document.schemaVersion() != CURRENT_SCHEMA_VERSION) {
                throw new SessionPersistenceException(
                        "Unsupported session storage schema version " + document.schemaVersion()
                                + " in " + storageFile
                                + "; supported version is " + CURRENT_SCHEMA_VERSION);
            }
            if (document.sessions() == null) {
                throw new SessionPersistenceException("Session storage does not contain a sessions array: " + storageFile);
            }

            long order = document.sessions().size();
            for (SessionDocument sessionDocument : document.sessions()) {
                if (sessionDocument == null) {
                    throw new SessionPersistenceException("Session storage contains a null session: " + storageFile);
                }
                ChatSession session = toDomain(sessionDocument);
                if (sessions.putIfAbsent(session.id(), session) != null) {
                    throw new SessionPersistenceException(
                            "Session storage contains duplicate session id " + session.id() + ": " + storageFile);
                }
                saveOrder.put(session.id(), order--);
            }
            nextSaveOrder = document.sessions().size();
        } catch (SessionPersistenceException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw new SessionPersistenceException("Failed to load session storage from " + storageFile, exception);
        }
    }

    private void persist() {
        Path parent = storageFile.getParent();
        Path temporaryFile = null;
        try {
            Files.createDirectories(parent);
            String temporaryPrefix = storageFile.getFileName().toString();
            if (temporaryPrefix.length() < 3) {
                temporaryPrefix = (temporaryPrefix + "___").substring(0, 3);
            }
            temporaryFile = Files.createTempFile(parent, temporaryPrefix, ".tmp");
            StoreDocument document = new StoreDocument(
                    CURRENT_SCHEMA_VERSION,
                    findAll().stream().map(JsonSessionRepository::fromDomain).toList()
            );
            objectMapper.writeValue(temporaryFile.toFile(), document);
            replaceAtomically(temporaryFile, storageFile);
        } catch (IOException | RuntimeException exception) {
            throw new SessionPersistenceException("Failed to save session storage to " + storageFile, exception);
        } finally {
            if (temporaryFile != null) {
                try {
                    Files.deleteIfExists(temporaryFile);
                } catch (IOException cleanupException) {
                    System.getLogger(JsonSessionRepository.class.getName()).log(
                            System.Logger.Level.WARNING,
                            "Failed to remove temporary session storage file " + temporaryFile,
                            cleanupException);
                }
            }
        }
    }

    private static void replaceAtomically(Path temporaryFile, Path destination) throws IOException {
        try {
            Files.move(temporaryFile, destination,
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(temporaryFile, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void restore(UUID id, ChatSession previousSession, Long previousSaveOrder, long previousNextSaveOrder) {
        if (previousSession == null) {
            sessions.remove(id);
        } else {
            sessions.put(id, previousSession);
        }
        if (previousSaveOrder == null) {
            saveOrder.remove(id);
        } else {
            saveOrder.put(id, previousSaveOrder);
        }
        nextSaveOrder = previousNextSaveOrder;
    }

    private static SessionDocument fromDomain(ChatSession session) {
        return new SessionDocument(
                session.id().toString(),
                session.title(),
                session.mode().name(),
                session.workspace().toString(),
                new ModelSettingsDocument(
                        session.modelSettings().provider().id(),
                        session.modelSettings().endpoint().toString(),
                        session.modelSettings().model(),
                        session.modelSettings().apiKeyEnvironmentVariable(),
                        session.modelSettings().connectTimeout().toString(),
                        session.modelSettings().requestTimeout().toString()
                ),
                session.messages(),
                session.createdAt().toString(),
                session.updatedAt().toString(),
                session.planState() == null ? null : fromDomain(session.planState())
        );
    }

    private static ChatSession toDomain(SessionDocument document) {
        Objects.requireNonNull(document.id(), "Persisted session id must not be null");
        Objects.requireNonNull(document.mode(), "Persisted session mode must not be null");
        Objects.requireNonNull(document.workspace(), "Persisted workspace must not be null");
        Objects.requireNonNull(document.modelSettings(), "Persisted model settings must not be null");
        Objects.requireNonNull(document.messages(), "Persisted session messages must not be null");

        ModelSettingsDocument settings = document.modelSettings();
        ModelSettings modelSettings = new ModelSettings(
                ModelProvider.from(settings.provider()),
                URI.create(settings.endpoint()),
                settings.model(),
                settings.apiKeyEnvironmentVariable(),
                Duration.parse(settings.connectTimeout()),
                Duration.parse(settings.requestTimeout())
        );
        return new ChatSession(
                UUID.fromString(document.id()),
                document.title(),
                RunMode.valueOf(document.mode()),
                Path.of(document.workspace()),
                modelSettings,
                document.messages(),
                Instant.parse(document.createdAt()),
                Instant.parse(document.updatedAt()),
                document.planState() == null ? null : toDomain(document.planState())
        );
    }

    private static SessionPlanStateDocument fromDomain(SessionPlanState state) {
        return new SessionPlanStateDocument(
                state.originalRequest(),
                state.plan(),
                state.status().name(),
                state.revision(),
                state.researchSummary(),
                state.researchToolNames(),
                state.scopeExtensions().stream().map(JsonSessionRepository::fromDomain).toList(),
                state.updatedAt().toString(),
                state.approvedRevision() == null ? null : fromDomain(state.approvedRevision())
        );
    }

    private static SessionPlanState toDomain(SessionPlanStateDocument document) {
        return new SessionPlanState(
                document.originalRequest(),
                document.plan(),
                SessionPlanState.Status.valueOf(document.status()),
                document.revision(),
                document.researchSummary(),
                document.researchToolNames(),
                document.scopeExtensions().stream().map(JsonSessionRepository::toDomain).toList(),
                Instant.parse(document.updatedAt()),
                document.approvedRevision() == null ? null : toDomain(document.approvedRevision())
        );
    }

    private static ScopeExtensionDocument fromDomain(SessionPlanState.ScopeExtension extension) {
        return new ScopeExtensionDocument(
                extension.paths(), extension.reason(), extension.approvedAt().toString());
    }

    private static SessionPlanState.ScopeExtension toDomain(ScopeExtensionDocument document) {
        return new SessionPlanState.ScopeExtension(
                document.paths(), document.reason(), Instant.parse(document.approvedAt()));
    }

    private static ApprovedRevisionDocument fromDomain(SessionPlanState.ApprovedRevision revision) {
        return new ApprovedRevisionDocument(
                revision.originalRequest(),
                revision.plan(),
                revision.revision(),
                revision.researchSummary(),
                revision.researchToolNames(),
                revision.scopeExtensions().stream().map(JsonSessionRepository::fromDomain).toList(),
                revision.updatedAt().toString()
        );
    }

    private static SessionPlanState.ApprovedRevision toDomain(ApprovedRevisionDocument document) {
        return new SessionPlanState.ApprovedRevision(
                document.originalRequest(),
                document.plan(),
                document.revision(),
                document.researchSummary(),
                document.researchToolNames(),
                document.scopeExtensions().stream().map(JsonSessionRepository::toDomain).toList(),
                Instant.parse(document.updatedAt())
        );
    }

    private record StoreDocument(int schemaVersion, List<SessionDocument> sessions) {
    }

    private record SessionDocument(
            String id,
            String title,
            String mode,
            String workspace,
            ModelSettingsDocument modelSettings,
            List<ChatMessage> messages,
            String createdAt,
            String updatedAt,
            SessionPlanStateDocument planState
    ) {
    }

    private record ModelSettingsDocument(
            String provider,
            String endpoint,
            String model,
            String apiKeyEnvironmentVariable,
            String connectTimeout,
            String requestTimeout
    ) {
    }

    private record SessionPlanStateDocument(
            String originalRequest,
            AgentPlan plan,
            String status,
            int revision,
            String researchSummary,
            List<String> researchToolNames,
            List<ScopeExtensionDocument> scopeExtensions,
            String updatedAt,
            ApprovedRevisionDocument approvedRevision
    ) {
    }

    private record ScopeExtensionDocument(List<String> paths, String reason, String approvedAt) {
    }

    private record ApprovedRevisionDocument(
            String originalRequest,
            AgentPlan plan,
            int revision,
            String researchSummary,
            List<String> researchToolNames,
            List<ScopeExtensionDocument> scopeExtensions,
            String updatedAt
    ) {
    }
}
