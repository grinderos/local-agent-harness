package harness.agent.budget;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import harness.cancellation.CancellationToken;
import harness.model.ToolCall;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.LongSupplier;

/** Mutable, task-scoped budget shared by workspace research, planning and execution. */
public final class TaskBudget {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final long maxDurationNanos;
    private final int maxToolCalls;
    private final int maxIdenticalToolCalls;
    private final long startedAtNanos;
    private final LongSupplier nanoTime;
    private final CancellationToken cancellationToken;
    private final Map<String, Integer> identicalCallCounts = new HashMap<>();

    private long pausedAtNanos;
    private boolean paused;
    private long pausedNanos;
    private int toolCallsUsed;

    public TaskBudget(Duration maxDuration, int maxToolCalls, int maxIdenticalToolCalls) {
        this(maxDuration, maxToolCalls, maxIdenticalToolCalls, System::nanoTime, CancellationToken.none());
    }

    public TaskBudget(
            Duration maxDuration,
            int maxToolCalls,
            int maxIdenticalToolCalls,
            CancellationToken cancellationToken
    ) {
        this(maxDuration, maxToolCalls, maxIdenticalToolCalls, System::nanoTime, cancellationToken);
    }

    TaskBudget(
            Duration maxDuration,
            int maxToolCalls,
            int maxIdenticalToolCalls,
            LongSupplier nanoTime
    ) {
        this(maxDuration, maxToolCalls, maxIdenticalToolCalls, nanoTime, CancellationToken.none());
    }

    TaskBudget(
            Duration maxDuration,
            int maxToolCalls,
            int maxIdenticalToolCalls,
            LongSupplier nanoTime,
            CancellationToken cancellationToken
    ) {
        Objects.requireNonNull(maxDuration, "Maximum task duration must not be null");
        if (maxDuration.isZero() || maxDuration.isNegative()) {
            throw new IllegalArgumentException("Maximum task duration must be greater than zero");
        }
        if (maxToolCalls <= 0) {
            throw new IllegalArgumentException("Maximum task tool calls must be greater than zero");
        }
        if (maxIdenticalToolCalls <= 0) {
            throw new IllegalArgumentException("Maximum identical tool calls must be greater than zero");
        }
        this.nanoTime = Objects.requireNonNull(nanoTime, "Clock must not be null");
        this.cancellationToken = Objects.requireNonNull(cancellationToken, "Cancellation token must not be null");
        try {
            this.maxDurationNanos = maxDuration.toNanos();
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("Maximum task duration is too large", exception);
        }
        this.maxToolCalls = maxToolCalls;
        this.maxIdenticalToolCalls = maxIdenticalToolCalls;
        this.startedAtNanos = nanoTime.getAsLong();
    }

    /** Compatibility path for direct Agent/Planner use outside TaskManager-managed tasks. */
    public static TaskBudget unlimited() {
        return new TaskBudget(Duration.ofNanos(Long.MAX_VALUE), Integer.MAX_VALUE,
                Integer.MAX_VALUE, CancellationToken.none());
    }

    public CancellationToken cancellationToken() {
        return cancellationToken;
    }

    /**
     * Starts a new model-driven Agent phase while retaining the task-wide time and total-call
     * budgets. Identical-call protection is local to one Agent loop, because Research and Execution
     * are separate loops that may legitimately inspect the same path.
     */
    public synchronized void beginAgentPhase() {
        cancellationToken.throwIfCancellationRequested();
        identicalCallCounts.clear();
    }

    /** Checks cancellation first, then the active-time deadline. */
    public synchronized void checkTimeLimit(String phase) throws TaskBudgetExceededException {
        if (phase == null || phase.isBlank()) {
            throw new IllegalArgumentException("Task budget phase must not be empty");
        }
        cancellationToken.throwIfCancellationRequested();
        long elapsed = elapsedNanos();
        if (elapsed >= maxDurationNanos) {
            throw new TaskBudgetExceededException(
                    "Task time budget exceeded during " + phase + " (limit "
                            + Duration.ofNanos(maxDurationNanos).toSeconds() + " seconds)"
            );
        }
    }

    /** Reserves an entire assistant tool-call batch before any member is dispatched. */
    public synchronized void reserveToolCalls(List<ToolCall> calls, String phase) throws IOException {
        Objects.requireNonNull(calls, "Tool calls must not be null");
        if (calls.isEmpty()) {
            return;
        }
        checkTimeLimit(phase);

        if ((long) toolCallsUsed + calls.size() > maxToolCalls) {
            throw new TaskBudgetExceededException(
                    "Task tool-call budget exceeded during " + phase + ": limit " + maxToolCalls
                            + ", already used " + toolCallsUsed + ", requested " + calls.size()
            );
        }

        Map<String, Integer> pendingOccurrences = new LinkedHashMap<>();
        for (ToolCall call : calls) {
            if (call == null || call.function() == null
                    || call.function().name() == null || call.function().name().isBlank()) {
                throw new IllegalArgumentException("Malformed tool call cannot be checked by task loop protection");
            }

            String name = call.function().name();
            String fingerprint = fingerprint(name, call.function().arguments());
            int occurrence = identicalCallCounts.getOrDefault(fingerprint, 0)
                    + pendingOccurrences.getOrDefault(fingerprint, 0) + 1;
            if (occurrence > maxIdenticalToolCalls) {
                throw new TaskBudgetExceededException(
                        "Repeated identical tool-call limit exceeded during " + phase
                                + " for tool '" + name + "': maximum " + maxIdenticalToolCalls
                                + " occurrences within one Agent phase. Possible model loop."
                );
            }
            pendingOccurrences.merge(fingerprint, 1, Integer::sum);
        }

        pendingOccurrences.forEach((fingerprint, count) ->
                identicalCallCounts.merge(fingerprint, count, Integer::sum));
        toolCallsUsed += calls.size();
    }

    /** Pauses active-time accounting while the application waits for a human decision. */
    public synchronized void pause() {
        if (paused) {
            throw new IllegalStateException("Task budget is already paused");
        }
        pausedAtNanos = nanoTime.getAsLong();
        paused = true;
    }

    /** Resumes active-time accounting. Safe to call from a finally block. */
    public synchronized void resume() {
        if (!paused) {
            return;
        }
        long now = nanoTime.getAsLong();
        pausedNanos += Math.max(0, now - pausedAtNanos);
        paused = false;
    }

    public synchronized int toolCallsUsed() {
        return toolCallsUsed;
    }

    public synchronized int remainingToolCalls() {
        return Math.max(0, maxToolCalls - toolCallsUsed);
    }

    public synchronized Duration elapsedActiveTime() {
        return Duration.ofNanos(elapsedNanos());
    }

    private long elapsedNanos() {
        long end = paused ? pausedAtNanos : nanoTime.getAsLong();
        return Math.max(0, end - startedAtNanos - pausedNanos);
    }

    private String fingerprint(String toolName, Map<String, Object> arguments) throws IOException {
        Map<String, Object> canonicalArguments = canonicalizeMap(arguments);
        String serialized;
        try {
            serialized = OBJECT_MAPPER.writeValueAsString(List.of(toolName, canonicalArguments));
        } catch (JsonProcessingException exception) {
            throw new IOException("Cannot create a stable fingerprint for a tool call", exception);
        }

        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(serialized.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    private Map<String, Object> canonicalizeMap(Map<String, Object> arguments) {
        TreeMap<String, Object> canonical = new TreeMap<>();
        if (arguments != null) {
            arguments.forEach((key, value) -> canonical.put(String.valueOf(key), canonicalize(value)));
        }
        return canonical;
    }

    private Object canonicalize(Object value) {
        if (value instanceof Map<?, ?> map) {
            TreeMap<String, Object> canonical = new TreeMap<>();
            map.forEach((key, nestedValue) -> canonical.put(String.valueOf(key), canonicalize(nestedValue)));
            return canonical;
        }
        if (value instanceof Collection<?> collection) {
            List<Object> canonical = new ArrayList<>(collection.size());
            collection.forEach(item -> canonical.add(canonicalize(item)));
            return canonical;
        }
        if (value != null && value.getClass().isArray()) {
            int length = java.lang.reflect.Array.getLength(value);
            List<Object> canonical = new ArrayList<>(length);
            for (int i = 0; i < length; i++) {
                canonical.add(canonicalize(java.lang.reflect.Array.get(value, i)));
            }
            return canonical;
        }
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean) {
            return value;
        }
        return String.valueOf(value);
    }
}
