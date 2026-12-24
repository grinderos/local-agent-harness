package harness.console;

import harness.application.message.ApplicationMessageService;
import harness.application.message.SessionMessageResult;
import harness.application.session.ChatSession;
import harness.application.session.PlanCommand;
import harness.application.session.SessionDeletionService;
import harness.application.session.SessionService;
import harness.application.task.TaskExecutionReport;
import harness.application.task.TaskSnapshot;
import harness.application.task.TaskState;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Scanner;
import java.util.UUID;

/** Interactive console frontend. Business operations are delegated to application services. */
public final class ConsoleApplication {

    private static final String HELP = """
            Available commands:
              /help                         Show this help
              /new [chat|plan|agent]         Create a new session (CHAT by default)
              /mode <chat|plan|agent>        Change the active session mode
              /sessions                     List known sessions
              /use <session-id>              Switch active session
              /delete <session-id>           Delete a session and its task history
              /delete all                   Delete all other sessions; keep the active session
              /repo                         Show the active workspace
              /repo <directory>              Change the active workspace
              /model                        Show active model settings
              /model <provider> [model-id]   Change provider and optionally model
              /plan <new|update>             Apply a plan command to the next /send message
              /send                         Enter multi-line message mode; finish with /end
              /exit                         Exit the application

            Messages are sent only with /send. Enter or paste the message, then enter /end on a separate line.
            Plain text entered at the main prompt is not sent; use /send to start a message.
            When pasting, include a line break after /end; otherwise press Enter to complete that delimiter line.
            CHAT sends a normal multi-turn conversation. PLAN researches the workspace with read-only tools
            and creates a draft plan without modifying files. AGENT asks for approval before first execution,
            then continues using the approved session plan. Use /plan new or /plan update to propose a revision.

            Deleting a session permanently removes its messages, plan and associated task reports.
            The console asks for the exact confirmation token DELETE before removal.
            /delete all removes every other session and task report, including orphaned task records, but
            keeps the active session and its complete history. It requires the exact token DELETE ALL.
            """;

    private final ConsoleInput input;
    private final PrintStream output;
    private final SessionService sessionService;
    private final ApplicationMessageService messageService;
    private final SessionDeletionService sessionDeletionService;

    private UUID activeSessionId;

    /** Compatibility constructor for frontends/tests that do not expose session deletion. */
    public ConsoleApplication(
            ConsoleInput input,
            PrintStream output,
            SessionService sessionService,
            ApplicationMessageService messageService
    ) {
        this(input, output, sessionService, messageService, null);
    }

    public ConsoleApplication(
            ConsoleInput input,
            PrintStream output,
            SessionService sessionService,
            ApplicationMessageService messageService,
            SessionDeletionService sessionDeletionService
    ) {
        this.input = Objects.requireNonNull(input, "Console input must not be null");
        this.output = Objects.requireNonNull(output, "Output stream must not be null");
        this.sessionService = Objects.requireNonNull(sessionService, "Session service must not be null");
        this.messageService = Objects.requireNonNull(messageService, "Application message service must not be null");
        this.sessionDeletionService = sessionDeletionService;
    }

    /** Compatibility constructor; the Scanner is shared through the single ConsoleInput owner. */
    @SuppressWarnings("removal")
    @Deprecated(forRemoval = true)
    public ConsoleApplication(
            Scanner scanner,
            PrintStream output,
            SessionService sessionService,
            ApplicationMessageService messageService
    ) {
        this(ConsoleInput.shared(scanner), output, sessionService, messageService, null);
    }

    /** Starts the REPL and returns when /exit is entered or input reaches EOF. */
    public void run() {
        initializeActiveSession();
        output.println("Local Agent Harness");
        output.println("Type /help to see available commands.");
        output.println("Active session: " + activeSessionId);

        boolean shouldContinue = true;
        while (shouldContinue) {
            ChatSession session = activeSession();
            output.print("[" + LocalDateTime.now() + "] " + "harness[" + session.mode() + "]> ");
            output.flush();

            Optional<String> nextLine = readLine();
            if (nextLine.isEmpty()) {
                break;
            }

            String line = nextLine.get().trim();
            if (line.isEmpty()) {
                continue;
            }

            if (line.startsWith("/")) {
                shouldContinue = executeCommand(line);
            } else {
                output.println("[INFO] To send a message, use /send, enter the text, then finish with /end.");
            }
        }

        output.println("Goodbye.");
    }

    private Optional<String> readLine() {
        try {
            return input.readLine();
        } catch (IOException exception) {
            output.println("Console input failed: " + safeMessage(exception));
            return Optional.empty();
        }
    }

    private void initializeActiveSession() {
        List<ChatSession> sessions = sessionService.getSessions();
        activeSessionId = sessions.isEmpty()
                ? sessionService.createSession(RunMode.CHAT).id()
                : sessions.getFirst().id();
    }

    /** Returns false only when the user requests that the REPL exit. */
    private boolean executeCommand(String rawCommand) {
        int separator = firstWhitespace(rawCommand);
        String command = (separator < 0 ? rawCommand.substring(1) : rawCommand.substring(1, separator))
                .toLowerCase(java.util.Locale.ROOT);
        String arguments = separator < 0 ? "" : rawCommand.substring(separator).trim();

        try {
            switch (command) {
                case "help" -> showHelp(arguments);
                case "new" -> createSession(arguments);
                case "mode" -> changeMode(arguments);
                case "sessions" -> listSessions(arguments);
                case "use" -> switchSession(arguments);
                case "delete" -> deleteSession(arguments);
                case "repo" -> changeWorkspace(arguments);
                case "model" -> changeModel(arguments);
                case "plan" -> queuePlanCommand(arguments);
                case "send" -> sendMultilineMessage(arguments);
                case "exit", "quit" -> {
                    exit(arguments);
                    return false;
                }
                default -> output.println("Unknown command: /" + command + ". Type /help for available commands.");
            }
        } catch (RuntimeException exception) {
            output.println("Command failed: " + safeMessage(exception));
        }
        return true;
    }

    /** Reads one logical message until /end, preserving embedded and blank lines. */
    private void sendMultilineMessage(String arguments) {
        requireNoArguments("/send", arguments);
        output.println("Enter message text. Finish with a line containing /end.");
        output.flush();

        List<String> lines = new ArrayList<>();
        boolean terminated = false;
        while (true) {
            Optional<String> nextLine = readLine();
            if (nextLine.isEmpty()) {
                break;
            }
            String line = nextLine.get();
            if ("/end".equals(line.trim())) {
                terminated = true;
                break;
            }
            lines.add(line);
        }

        if (!terminated) {
            output.println("Multi-line message discarded: /end was not received.");
            return;
        }

        String content = String.join("\n", lines);
        if (content.isBlank()) {
            output.println("Message is empty; nothing was sent.");
            return;
        }
        sendMessage(content);
    }

    private void showHelp(String arguments) {
        requireNoArguments("/help", arguments);
        output.println(HELP);
    }

    private void createSession(String arguments) {
        RunMode mode = arguments.isBlank() ? RunMode.CHAT : RunMode.from(arguments);
        ChatSession current = activeSession();
        messageService.clearQueuedPlanCommand(current.id());
        ChatSession created = sessionService.createSession(mode, current.workspace(), current.modelSettings());
        activeSessionId = created.id();
        output.println("Created " + mode + " session: " + created.id());
    }

    private void changeMode(String arguments) {
        if (arguments.isBlank()) {
            throw new IllegalArgumentException("Usage: /mode <chat|plan|agent>");
        }
        RunMode mode = RunMode.from(arguments);
        if (activeSession().mode() != mode) {
            messageService.clearQueuedPlanCommand(activeSessionId);
        }
        ChatSession updated = sessionService.changeMode(activeSessionId, mode);
        output.println("Session mode changed to: " + updated.mode());
    }

    private void listSessions(String arguments) {
        requireNoArguments("/sessions", arguments);
        List<ChatSession> sessions = sessionService.getSessions();
        if (sessions.isEmpty()) {
            output.println("No sessions.");
            return;
        }

        output.println("Sessions:");
        for (ChatSession session : sessions) {
            String marker = session.id().equals(activeSessionId) ? "*" : " ";
            output.printf("%s %s | %s | %s | %s%n",
                    marker, session.id(), session.mode(), session.title(), session.workspace());
        }
    }

    private void switchSession(String arguments) {
        if (arguments.isBlank()) {
            throw new IllegalArgumentException("Usage: /use <session-id>");
        }

        UUID sessionId = parseSessionId(arguments, "/use");
        ChatSession selected = sessionService.markActive(sessionId);
        if (!selected.id().equals(activeSessionId)) {
            messageService.clearQueuedPlanCommand(activeSessionId);
        }
        activeSessionId = selected.id();
        output.println("Active session: " + selected.id());
    }

    private void deleteSession(String arguments) {
        if (arguments.isBlank()) {
            throw new IllegalArgumentException("Usage: /delete <session-id|all>");
        }
        if (sessionDeletionService == null) {
            throw new IllegalStateException("Session deletion is not configured in this frontend instance");
        }

        if ("all".equalsIgnoreCase(arguments)) {
            deleteAllSessionsExceptActive();
            return;
        }

        UUID sessionId = parseSessionId(arguments, "/delete");
        ChatSession sessionToDelete = sessionService.getSession(sessionId);
        int associatedTaskCount = messageService.getTasksForSession(sessionId).size();
        output.printf("Permanently delete session %s (%s) and %d associated task report(s)?%n",
                sessionToDelete.id(), sessionToDelete.title(), associatedTaskCount);
        output.println("[" + LocalDateTime.now() +"] " + "Type DELETE on a separate line to confirm; any other input cancels.");
        output.flush();

        String confirmation = readLine().orElse("").trim();
        if (!"DELETE".equals(confirmation)) {
            output.println("Session deletion cancelled.");
            return;
        }

        boolean deletingActiveSession = sessionId.equals(activeSessionId);
        messageService.clearQueuedPlanCommand(sessionId);
        SessionDeletionService.DeletionResult result = sessionDeletionService.deleteSession(sessionId);
        output.printf("Deleted session %s and %d associated task record(s).%n",
                result.sessionId(), result.deletedTaskCount());

        if (deletingActiveSession) {
            activateReplacementSession(sessionToDelete);
        }
    }

    private void deleteAllSessionsExceptActive() {
        SessionDeletionService.BulkDeletionPreview preview =
                sessionDeletionService.previewDeleteAllExcept(activeSessionId);
        if (preview.sessionCount() == 0 && preview.taskCount() == 0) {
            output.println("Nothing to delete; the active session and its history are already the only records.");
            return;
        }

        output.printf("Permanently delete %d other session(s) and %d task report(s)?%n",
                preview.sessionCount(), preview.taskCount());
        if (preview.orphanedTaskCount() > 0) {
            output.printf("This includes %d orphaned task record(s) with no existing session.%n",
                    preview.orphanedTaskCount());
        }
        output.printf("The active session %s and its complete history will be kept.%n", activeSessionId);
        output.println("[" + LocalDateTime.now() +"] " + "Type DELETE ALL on a separate line to confirm; any other input cancels.");
        output.flush();

        String confirmation = readLine().orElse("").trim();
        if (!"DELETE ALL".equals(confirmation)) {
            output.println("Bulk session deletion cancelled.");
            return;
        }

        List<UUID> deletedSessionIds = sessionService.getSessions().stream()
                .map(ChatSession::id)
                .filter(id -> !id.equals(activeSessionId))
                .toList();
        SessionDeletionService.BulkDeletionResult result =
                sessionDeletionService.deleteAllExcept(activeSessionId);
        deletedSessionIds.forEach(messageService::clearQueuedPlanCommand);

        output.printf("Deleted %d session(s) and %d task record(s) (%d orphaned).%n",
                result.deletedSessionCount(), result.deletedTaskCount(), result.deletedOrphanedTaskCount());
        output.println("Active session kept: " + activeSessionId);
    }

    private void activateReplacementSession(ChatSession deletedSession) {
        List<ChatSession> remaining = sessionService.getSessions();
        if (remaining.isEmpty()) {
            activeSessionId = sessionService.createSession(
                    RunMode.CHAT, deletedSession.workspace(), deletedSession.modelSettings()).id();
        } else {
            activeSessionId = sessionService.markActive(remaining.getFirst().id()).id();
        }
        output.println("Active session: " + activeSessionId);
    }

    private UUID parseSessionId(String value, String command) {
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Usage: " + command + " <valid-session-uuid>");
        }
    }

    private void changeWorkspace(String arguments) {
        ChatSession current = activeSession();
        if (arguments.isBlank()) {
            output.println("Workspace: " + current.workspace());
            return;
        }

        Path workspace = Path.of(unquote(arguments)).toAbsolutePath().normalize();
        if (!Files.isDirectory(workspace)) {
            throw new IllegalArgumentException("Workspace directory does not exist: " + workspace);
        }

        if (!current.workspace().equals(workspace)) {
            messageService.clearQueuedPlanCommand(activeSessionId);
        }
        ChatSession updated = sessionService.changeWorkspace(activeSessionId, workspace);
        output.println("Workspace changed to: " + updated.workspace());
    }

    private void changeModel(String arguments) {
        ChatSession current = activeSession();
        if (arguments.isBlank()) {
            ModelSettings settings = current.modelSettings();
            output.printf("Model: provider=%s, model=%s, endpoint=%s, apiKeyEnv=%s%n",
                    settings.provider().id(), settings.model(), settings.endpoint(),
                    settings.apiKeyEnvironmentVariable() == null ? "not set" : settings.apiKeyEnvironmentVariable());
            return;
        }

        String[] parts = arguments.split("\\s+", 2);
        ModelProvider provider = ModelProvider.from(parts[0]);
        ModelSettings defaults = ModelSettings.defaultsFor(provider);
        String model = parts.length == 2 ? parts[1].trim() : defaults.model();
        ModelSettings updatedSettings = new ModelSettings(
                provider,
                defaults.endpoint(),
                model,
                defaults.apiKeyEnvironmentVariable(),
                defaults.connectTimeout(),
                defaults.requestTimeout()
        );

        sessionService.changeModelSettings(activeSessionId, updatedSettings);
        output.println("Model changed: provider=" + provider.id() + ", model=" + model);
        output.println("Credentials are read from environment variable: "
                + (updatedSettings.apiKeyEnvironmentVariable() == null
                ? "not required/configured" : updatedSettings.apiKeyEnvironmentVariable()));
    }

    private void queuePlanCommand(String arguments) {
        PlanCommand command = switch (arguments.toLowerCase(java.util.Locale.ROOT)) {
            case "new" -> PlanCommand.NEW;
            case "update" -> PlanCommand.UPDATE;
            default -> throw new IllegalArgumentException("Usage: /plan <new|update>");
        };
        messageService.queuePlanCommand(activeSessionId, command);
        output.println("Plan command queued for the next /send message: " + command.name().toLowerCase(java.util.Locale.ROOT));
    }

    private void exit(String arguments) {
        requireNoArguments("/exit", arguments);
    }

    private void sendMessage(String content) {
        try {
            SessionMessageResult result = messageService.sendMessage(activeSessionId, content);
            output.println();
            output.println(result.mode() == RunMode.CHAT ? "Assistant:" : result.mode() + " result:");
            output.println(result.content());
            result.executionReport().ifPresent(this::printExecutionReport);
            output.println();
        } catch (IOException | RuntimeException exception) {
            output.println("Request failed: " + safeMessage(exception));
            printLatestFailedTaskReport(content);
        }
    }

    private void printLatestFailedTaskReport(String userRequest) {
        try {
            ChatSession session = activeSession();
            if (session.mode() == RunMode.CHAT) {
                return;
            }
            messageService.getTasksForSession(activeSessionId).stream()
                    .filter(task -> task.state() == TaskState.FAILED
                            && task.mode() == session.mode()
                            && task.userRequest().equals(userRequest.trim()))
                    .max(Comparator.comparing(TaskSnapshot::createdAt))
                    .map(TaskSnapshot::executionReport)
                    .ifPresent(this::printExecutionReport);
        } catch (RuntimeException exception) {
            System.getLogger(ConsoleApplication.class.getName()).log(
                    System.Logger.Level.WARNING, "Failed to display the structured task report", exception);
        }
    }

    private void printExecutionReport(TaskExecutionReport report) {
        output.println();
        output.println("Execution summary:");
        output.println("  Outcome: " + report.completionReason());

        if (!report.toolExecutions().isEmpty()) {
            long succeeded = count(report, TaskExecutionReport.ToolOutcome.SUCCEEDED);
            long failed = count(report, TaskExecutionReport.ToolOutcome.FAILED);
            long rejected = count(report, TaskExecutionReport.ToolOutcome.APPROVAL_REJECTED);
            long cancelled = count(report, TaskExecutionReport.ToolOutcome.CANCELLED);
            long interrupted = count(report, TaskExecutionReport.ToolOutcome.INTERRUPTED);
            output.printf("  Tool calls: %d (success: %d, failed: %d, approval rejected: %d, cancelled: %d, interrupted: %d)%n",
                    report.toolExecutions().size(), succeeded, failed, rejected, cancelled, interrupted);
        }

        if (!report.fileChanges().isEmpty()) {
            output.println("  Changed files:");
            report.fileChanges().forEach(change ->
                    output.println("    " + change.type() + " " + change.path()));
        }

        if (!report.validations().isEmpty()) {
            output.println("  Validations:");
            List<TaskExecutionReport.ValidationResult> superseded = report.supersededValidations();
            report.validations().forEach(validation -> {
                boolean isSuperseded = superseded.stream().anyMatch(previous -> previous == validation);
                String attemptLabel = isSuperseded ? " [SUPERSEDED]" : " [LATEST FOR TARGET]";
                String exitCode = validation.exitCode() == null ? "" : " (exit code " + validation.exitCode() + ")";
                output.println("    " + validation.name() + " " + validation.invocationSummary()
                        + " - " + validation.status() + exitCode + attemptLabel);
            });
        }

        if (!report.attentionItems().isEmpty()) {
            output.println("  Needs attention:");
            report.attentionItems().forEach(item -> output.println("    - " + item));
        }
    }

    private long count(TaskExecutionReport report, TaskExecutionReport.ToolOutcome outcome) {
        return report.toolExecutions().stream().filter(execution -> execution.outcome() == outcome).count();
    }

    private ChatSession activeSession() {
        if (activeSessionId == null) {
            throw new IllegalStateException("No active session");
        }
        return sessionService.getSession(activeSessionId);
    }

    private static int firstWhitespace(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isWhitespace(value.charAt(i))) {
                return i;
            }
        }
        return -1;
    }

    private static String unquote(String value) {
        if (value.length() >= 2) {
            char first = value.charAt(0);
            char last = value.charAt(value.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return value.substring(1, value.length() - 1);
            }
        }
        return value;
    }

    private static void requireNoArguments(String command, String arguments) {
        if (!arguments.isBlank()) {
            throw new IllegalArgumentException("Usage: " + command);
        }
    }

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }
}
