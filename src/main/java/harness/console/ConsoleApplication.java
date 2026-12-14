package harness.console;

import harness.application.message.ApplicationMessageService;
import harness.application.message.SessionMessageResult;
import harness.application.session.ChatSession;
import harness.application.session.SessionService;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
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
              /repo                         Show the active workspace
              /repo <directory>              Change the active workspace
              /model                        Show active model settings
              /model <provider> [model-id]   Change provider and optionally model
              /exit                         Exit the application

            Send a message by entering text without a leading '/'.
            CHAT sends a normal multi-turn conversation. PLAN researches the workspace with read-only tools
            and creates a plan without modifying files or running builds. AGENT researches the workspace,
            asks for plan approval, and only then starts implementation with the permitted tools.
            """;

    private final Scanner input;
    private final PrintStream output;
    private final SessionService sessionService;
    private final ApplicationMessageService messageService;

    private UUID activeSessionId;

    public ConsoleApplication(
            Scanner input,
            PrintStream output,
            SessionService sessionService,
            ApplicationMessageService messageService
    ) {
        this.input = Objects.requireNonNull(input, "Input scanner must not be null");
        this.output = Objects.requireNonNull(output, "Output stream must not be null");
        this.sessionService = Objects.requireNonNull(sessionService, "Session service must not be null");
        this.messageService = Objects.requireNonNull(messageService, "Application message service must not be null");
    }

    /** Starts the REPL and returns when /exit is entered or input reaches EOF. */
    public void run() {
        initializeActiveSession();
        output.println("Local Agent Harness");
        output.println("Type /help to see available commands.");
        output.println("Active session: " + activeSessionId);

        boolean running = true;
        while (running) {
            ChatSession session = activeSession();
            output.print("harness[" + session.mode() + "]> ");
            output.flush();

            if (!input.hasNextLine()) {
                break;
            }

            String line = input.nextLine().trim();
            if (line.isEmpty()) {
                continue;
            }

            if (line.startsWith("/")) {
                running = executeCommand(line);
            } else {
                sendMessage(line);
            }
        }

        output.println("Goodbye.");
    }

    private void initializeActiveSession() {
        List<ChatSession> sessions = sessionService.getSessions();
        activeSessionId = sessions.isEmpty()
                ? sessionService.createSession(RunMode.CHAT).id()
                : sessions.getFirst().id();
    }

    private boolean executeCommand(String rawCommand) {
        int separator = firstWhitespace(rawCommand);
        String command = (separator < 0 ? rawCommand.substring(1) : rawCommand.substring(1, separator))
                .toLowerCase(Locale.ROOT);
        String arguments = separator < 0 ? "" : rawCommand.substring(separator).trim();

        try {
            return switch (command) {
                case "help" -> showHelp(arguments);
                case "new" -> createSession(arguments);
                case "mode" -> changeMode(arguments);
                case "sessions" -> listSessions(arguments);
                case "use" -> switchSession(arguments);
                case "repo" -> changeWorkspace(arguments);
                case "model" -> changeModel(arguments);
                case "exit", "quit" -> exit(arguments);
                default -> {
                    output.println("Unknown command: /" + command + ". Type /help for available commands.");
                    yield true;
                }
            };
        } catch (RuntimeException exception) {
            output.println("Command failed: " + safeMessage(exception));
            return true;
        }
    }

    private boolean showHelp(String arguments) {
        requireNoArguments("/help", arguments);
        output.println(HELP);
        return true;
    }

    private boolean createSession(String arguments) {
        RunMode mode = arguments.isBlank() ? RunMode.CHAT : RunMode.from(arguments);
        ChatSession current = activeSession();
        ChatSession created = sessionService.createSession(mode, current.workspace(), current.modelSettings());
        activeSessionId = created.id();
        output.println("Created " + mode + " session: " + created.id());
        return true;
    }

    private boolean changeMode(String arguments) {
        if (arguments.isBlank()) {
            throw new IllegalArgumentException("Usage: /mode <chat|plan|agent>");
        }
        RunMode mode = RunMode.from(arguments);
        ChatSession updated = sessionService.changeMode(activeSessionId, mode);
        output.println("Session mode changed to: " + updated.mode());
        return true;
    }

    private boolean listSessions(String arguments) {
        requireNoArguments("/sessions", arguments);
        List<ChatSession> sessions = sessionService.getSessions();
        if (sessions.isEmpty()) {
            output.println("No sessions.");
            return true;
        }

        output.println("Sessions:");
        for (ChatSession session : sessions) {
            String marker = session.id().equals(activeSessionId) ? "*" : " ";
            output.printf("%s %s | %s | %s | %s%n",
                    marker, session.id(), session.mode(), session.title(), session.workspace());
        }
        return true;
    }

    private boolean switchSession(String arguments) {
        if (arguments.isBlank()) {
            throw new IllegalArgumentException("Usage: /use <session-id>");
        }

        UUID sessionId;
        try {
            sessionId = UUID.fromString(arguments);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Session id must be a valid UUID");
        }

        ChatSession selected = sessionService.getSession(sessionId);
        activeSessionId = selected.id();
        output.println("Active session: " + selected.id());
        return true;
    }

    private boolean changeWorkspace(String arguments) {
        ChatSession current = activeSession();
        if (arguments.isBlank()) {
            output.println("Workspace: " + current.workspace());
            return true;
        }

        Path workspace = Path.of(unquote(arguments)).toAbsolutePath().normalize();
        if (!Files.isDirectory(workspace)) {
            throw new IllegalArgumentException("Workspace directory does not exist: " + workspace);
        }

        ChatSession updated = sessionService.changeWorkspace(activeSessionId, workspace);
        output.println("Workspace changed to: " + updated.workspace());
        return true;
    }

    private boolean changeModel(String arguments) {
        ChatSession current = activeSession();
        if (arguments.isBlank()) {
            ModelSettings settings = current.modelSettings();
            output.printf("Model: provider=%s, model=%s, endpoint=%s, apiKeyEnv=%s%n",
                    settings.provider().id(), settings.model(), settings.endpoint(),
                    settings.apiKeyEnvironmentVariable() == null ? "not set" : settings.apiKeyEnvironmentVariable());
            return true;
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
        return true;
    }

    private boolean exit(String arguments) {
        requireNoArguments("/exit", arguments);
        return false;
    }

    private void sendMessage(String content) {
        try {
            SessionMessageResult result = messageService.sendMessage(activeSessionId, content);
            output.println();
            output.println(result.mode() == RunMode.CHAT ? "Assistant:" : result.mode() + " result:");
            output.println(result.content());
            output.println();
        } catch (IOException | RuntimeException exception) {
            output.println("Request failed: " + safeMessage(exception));
        }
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
