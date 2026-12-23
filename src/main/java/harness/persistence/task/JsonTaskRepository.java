package harness.persistence.task;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import harness.agent.planning.AgentPlan;
import harness.application.task.TaskExecutionReport;
import harness.application.task.TaskRepository;
import harness.application.task.TaskSnapshot;
import harness.config.RunMode;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
 * JSON-backed task storage.
 *
 * <p>The repository stores complete task snapshots, including the full validation-attempt audit
 * trail. Instants and enum values are represented explicitly in persistence documents so the
 * file format does not depend on additional Jackson modules. Writes are staged in the same
 * directory and replace the previous snapshot only after serialization succeeds.</p>
 *
 * <p>The file is intended for one application process. It is not a multi-process database.</p>
 */
public final class JsonTaskRepository implements TaskRepository {

    public static final int LEGACY_SCHEMA_VERSION = 1;
    public static final int CURRENT_SCHEMA_VERSION = 2;

    private final Path storageFile;
    private final ObjectMapper objectMapper;
    private final Map<UUID, TaskSnapshot> tasks = new LinkedHashMap<>();
    private final Map<UUID, Long> saveOrder = new HashMap<>();
    private long nextSaveOrder;

    public JsonTaskRepository(Path storageFile) {
        this.storageFile = Objects.requireNonNull(storageFile, "Task storage file must not be null")
                .toAbsolutePath()
                .normalize();
        this.objectMapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
        load();
    }

    @Override
    public synchronized TaskSnapshot save(TaskSnapshot task) {
        Objects.requireNonNull(task, "Task must not be null");

        UUID taskId = task.id();
        TaskSnapshot previousTask = tasks.get(taskId);
        Long previousSaveOrder = saveOrder.get(taskId);
        long previousNextSaveOrder = nextSaveOrder;

        tasks.put(taskId, task);
        saveOrder.put(taskId, ++nextSaveOrder);
        try {
            persist();
            return task;
        } catch (RuntimeException exception) {
            restore(taskId, previousTask, previousSaveOrder, previousNextSaveOrder);
            throw exception;
        }
    }

    @Override
    public synchronized Optional<TaskSnapshot> findById(UUID taskId) {
        Objects.requireNonNull(taskId, "Task id must not be null");
        return Optional.ofNullable(tasks.get(taskId));
    }

    @Override
    public synchronized List<TaskSnapshot> findAll() {
        return List.copyOf(orderedTasks());
    }

    @Override
    public synchronized List<TaskSnapshot> findBySessionId(UUID sessionId) {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        List<TaskSnapshot> result = new ArrayList<>();
        for (TaskSnapshot task : tasks.values()) {
            if (task.sessionId().equals(sessionId)) {
                result.add(task);
            }
        }
        result.sort(taskOrder());
        return List.copyOf(result);
    }

    /**
     * Removes all tasks owned by a session and persists the resulting snapshot as one operation.
     * If persistence fails, both the in-memory records and their ordering are restored.
     */
    @Override
    public synchronized List<TaskSnapshot> deleteBySessionId(UUID sessionId) {
        Objects.requireNonNull(sessionId, "Session id must not be null");

        List<TaskSnapshot> removedTasks = new ArrayList<>();
        Map<UUID, Long> removedOrders = new HashMap<>();
        for (TaskSnapshot task : tasks.values()) {
            if (task.sessionId().equals(sessionId)) {
                removedTasks.add(task);
                removedOrders.put(task.id(), saveOrder.get(task.id()));
            }
        }
        if (removedTasks.isEmpty()) {
            return List.of();
        }

        long previousNextSaveOrder = nextSaveOrder;
        removedTasks.forEach(task -> {
            tasks.remove(task.id());
            saveOrder.remove(task.id());
        });
        try {
            persist();
            return List.copyOf(removedTasks);
        } catch (RuntimeException exception) {
            removedTasks.forEach(task -> {
                tasks.put(task.id(), task);
                saveOrder.put(task.id(), removedOrders.get(task.id()));
            });
            nextSaveOrder = previousNextSaveOrder;
            throw exception;
        }
    }

    private void load() {
        if (Files.notExists(storageFile)) {
            return;
        }
        if (!Files.exists(storageFile)) {
            throw new TaskPersistenceException("Cannot determine whether task storage exists: " + storageFile);
        }
        if (!Files.isRegularFile(storageFile)) {
            throw new TaskPersistenceException("Task storage path is not a regular file: " + storageFile);
        }

        try {
            StoreDocument document = objectMapper.readValue(storageFile.toFile(), StoreDocument.class);
            if (document == null) {
                throw new TaskPersistenceException("Task storage file is empty: " + storageFile);
            }
            if (document.schemaVersion() != LEGACY_SCHEMA_VERSION
                    && document.schemaVersion() != CURRENT_SCHEMA_VERSION) {
                throw new TaskPersistenceException(
                        "Unsupported task storage schema version " + document.schemaVersion()
                                + " in " + storageFile
                                + "; supported versions are " + LEGACY_SCHEMA_VERSION
                                + " and " + CURRENT_SCHEMA_VERSION);
            }
            if (document.tasks() == null) {
                throw new TaskPersistenceException("Task storage does not contain a tasks array: " + storageFile);
            }

            long order = document.tasks().size();
            for (TaskDocument taskDocument : document.tasks()) {
                if (taskDocument == null) {
                    throw new TaskPersistenceException("Task storage contains a null task: " + storageFile);
                }
                TaskSnapshot task = toDomain(taskDocument);
                if (tasks.putIfAbsent(task.id(), task) != null) {
                    throw new TaskPersistenceException(
                            "Task storage contains duplicate task id " + task.id() + ": " + storageFile);
                }
                saveOrder.put(task.id(), order--);
            }
            nextSaveOrder = document.tasks().size();
        } catch (TaskPersistenceException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw new TaskPersistenceException("Failed to load task storage from " + storageFile, exception);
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
                    orderedTasks().stream().map(JsonTaskRepository::fromDomain).toList()
            );
            objectMapper.writeValue(temporaryFile.toFile(), document);
            replaceAtomically(temporaryFile, storageFile);
        } catch (IOException | RuntimeException exception) {
            throw new TaskPersistenceException("Failed to save task storage to " + storageFile, exception);
        } finally {
            if (temporaryFile != null) {
                try {
                    Files.deleteIfExists(temporaryFile);
                } catch (IOException cleanupException) {
                    System.getLogger(JsonTaskRepository.class.getName()).log(
                            System.Logger.Level.WARNING,
                            "Failed to remove temporary task storage file " + temporaryFile,
                            cleanupException);
                }
            }
        }
    }

    private List<TaskSnapshot> orderedTasks() {
        List<TaskSnapshot> result = new ArrayList<>(tasks.values());
        result.sort(taskOrder());
        return result;
    }

    private Comparator<TaskSnapshot> taskOrder() {
        return Comparator.comparing(TaskSnapshot::updatedAt).reversed()
                .thenComparing(Comparator.comparingLong(
                        (TaskSnapshot task) -> saveOrder.get(task.id())
                ).reversed());
    }

    private static void replaceAtomically(Path temporaryFile, Path destination) throws IOException {
        try {
            Files.move(temporaryFile, destination,
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(temporaryFile, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void restore(UUID id, TaskSnapshot previousTask, Long previousSaveOrder, long previousNextSaveOrder) {
        if (previousTask == null) {
            tasks.remove(id);
        } else {
            tasks.put(id, previousTask);
        }
        if (previousSaveOrder == null) {
            saveOrder.remove(id);
        } else {
            saveOrder.put(id, previousSaveOrder);
        }
        nextSaveOrder = previousNextSaveOrder;
    }

    private static TaskDocument fromDomain(TaskSnapshot task) {
        return new TaskDocument(
                task.id().toString(),
                task.sessionId().toString(),
                task.mode().name(),
                task.userRequest(),
                task.state().name(),
                task.researchSummary(),
                task.researchToolNames(),
                task.plan(),
                task.planApproved(),
                task.response(),
                task.failure(),
                fromDomain(task.executionReport()),
                task.createdAt().toString(),
                task.updatedAt().toString()
        );
    }

    private static TaskSnapshot toDomain(TaskDocument document) {
        Objects.requireNonNull(document.id(), "Persisted task id must not be null");
        Objects.requireNonNull(document.sessionId(), "Persisted task session id must not be null");
        Objects.requireNonNull(document.mode(), "Persisted task mode must not be null");
        Objects.requireNonNull(document.state(), "Persisted task state must not be null");
        Objects.requireNonNull(document.researchToolNames(), "Persisted research tool names must not be null");
        Objects.requireNonNull(document.executionReport(), "Persisted execution report must not be null");

        return new TaskSnapshot(
                UUID.fromString(document.id()),
                UUID.fromString(document.sessionId()),
                RunMode.valueOf(document.mode()),
                document.userRequest(),
                harness.application.task.TaskState.valueOf(document.state()),
                document.researchSummary(),
                document.researchToolNames(),
                document.plan(),
                document.planApproved(),
                document.response(),
                document.failure(),
                toDomain(document.executionReport()),
                Instant.parse(document.createdAt()),
                Instant.parse(document.updatedAt())
        );
    }

    private static ExecutionReportDocument fromDomain(TaskExecutionReport report) {
        return new ExecutionReportDocument(
                report.completionReason().name(),
                report.toolExecutions().stream().map(JsonTaskRepository::fromDomain).toList(),
                report.fileChanges().stream().map(JsonTaskRepository::fromDomain).toList(),
                report.validations().stream().map(JsonTaskRepository::fromDomain).toList(),
                report.attentionItems(),
                report.startedAt().toString(),
                instantToString(report.completedAt())
        );
    }

    private static TaskExecutionReport toDomain(ExecutionReportDocument document) {
        Objects.requireNonNull(document.completionReason(), "Persisted completion reason must not be null");
        Objects.requireNonNull(document.toolExecutions(), "Persisted tool executions must not be null");
        Objects.requireNonNull(document.fileChanges(), "Persisted file changes must not be null");
        Objects.requireNonNull(document.validations(), "Persisted validations must not be null");
        Objects.requireNonNull(document.attentionItems(), "Persisted attention items must not be null");

        return new TaskExecutionReport(
                TaskExecutionReport.CompletionReason.valueOf(document.completionReason()),
                document.toolExecutions().stream().map(JsonTaskRepository::toDomain).toList(),
                document.fileChanges().stream().map(JsonTaskRepository::toDomain).toList(),
                document.validations().stream().map(JsonTaskRepository::toDomain).toList(),
                document.attentionItems(),
                Instant.parse(document.startedAt()),
                stringToInstant(document.completedAt())
        );
    }

    private static ToolExecutionDocument fromDomain(TaskExecutionReport.ToolExecution execution) {
        return new ToolExecutionDocument(
                execution.phase().name(),
                execution.toolCallId(),
                execution.toolName(),
                execution.summary(),
                execution.outcome().name(),
                execution.outcomeSummary(),
                execution.startedAt().toString(),
                instantToString(execution.completedAt())
        );
    }

    private static TaskExecutionReport.ToolExecution toDomain(ToolExecutionDocument document) {
        return new TaskExecutionReport.ToolExecution(
                TaskExecutionReport.Phase.valueOf(document.phase()),
                document.toolCallId(),
                document.toolName(),
                document.summary(),
                TaskExecutionReport.ToolOutcome.valueOf(document.outcome()),
                document.outcomeSummary(),
                Instant.parse(document.startedAt()),
                stringToInstant(document.completedAt())
        );
    }

    private static FileChangeDocument fromDomain(TaskExecutionReport.FileChange change) {
        return new FileChangeDocument(
                change.phase().name(), change.type().name(), change.path(), change.occurredAt().toString());
    }

    private static TaskExecutionReport.FileChange toDomain(FileChangeDocument document) {
        return new TaskExecutionReport.FileChange(
                TaskExecutionReport.Phase.valueOf(document.phase()),
                TaskExecutionReport.ChangeType.valueOf(document.type()),
                document.path(),
                Instant.parse(document.occurredAt())
        );
    }

    private static ValidationDocument fromDomain(TaskExecutionReport.ValidationResult validation) {
        return new ValidationDocument(
                validation.phase().name(),
                validation.name(),
                validation.invocationSummary(),
                validation.status().name(),
                validation.exitCode(),
                validation.outputTruncated(),
                validation.diagnostic(),
                validation.startedAt().toString(),
                validation.completedAt().toString()
        );
    }

    private static TaskExecutionReport.ValidationResult toDomain(ValidationDocument document) {
        return new TaskExecutionReport.ValidationResult(
                TaskExecutionReport.Phase.valueOf(document.phase()),
                document.name(),
                document.invocationSummary(),
                TaskExecutionReport.ValidationStatus.valueOf(document.status()),
                document.exitCode(),
                document.outputTruncated(),
                document.diagnostic(),
                Instant.parse(document.startedAt()),
                Instant.parse(document.completedAt())
        );
    }

    private static String instantToString(Instant instant) {
        return instant == null ? null : instant.toString();
    }

    private static Instant stringToInstant(String instant) {
        return instant == null ? null : Instant.parse(instant);
    }

    private record StoreDocument(int schemaVersion, List<TaskDocument> tasks) {
    }

    private record TaskDocument(
            String id,
            String sessionId,
            String mode,
            String userRequest,
            String state,
            String researchSummary,
            List<String> researchToolNames,
            AgentPlan plan,
            Boolean planApproved,
            String response,
            String failure,
            ExecutionReportDocument executionReport,
            String createdAt,
            String updatedAt
    ) {
    }

    private record ExecutionReportDocument(
            String completionReason,
            List<ToolExecutionDocument> toolExecutions,
            List<FileChangeDocument> fileChanges,
            List<ValidationDocument> validations,
            List<String> attentionItems,
            String startedAt,
            String completedAt
    ) {
    }

    private record ToolExecutionDocument(
            String phase,
            String toolCallId,
            String toolName,
            String summary,
            String outcome,
            String outcomeSummary,
            String startedAt,
            String completedAt
    ) {
    }

    private record FileChangeDocument(String phase, String type, String path, String occurredAt) {
    }

    private record ValidationDocument(
            String phase,
            String name,
            String invocationSummary,
            String status,
            Integer exitCode,
            boolean outputTruncated,
            String diagnostic,
            String startedAt,
            String completedAt
    ) {
    }
}
