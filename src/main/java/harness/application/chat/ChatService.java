package harness.application.chat;

import harness.agent.context.ContextManager;
import harness.agent.context.ConversationCompactor;
import harness.api.ChatClient;
import harness.api.ChatClientProvider;
import harness.application.event.ApplicationEvent;
import harness.application.event.ApplicationEventPublisher;
import harness.application.event.ChatCompletedEvent;
import harness.application.event.ChatFailedEvent;
import harness.application.event.ChatStartedEvent;
import harness.application.session.ChatSession;
import harness.application.session.SessionService;
import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.Set;

/** Handles ordinary multi-turn chat without exposing project tools to the model. */
public class ChatService {

    private final SessionService sessionService;
    private final ChatClientProvider chatClientProvider;
    private final ApplicationEventPublisher eventPublisher;
    private final ContextManager contextManager;
    private final ConversationCompactor conversationCompactor;
    private final ConcurrentMap<ModelSettings, ChatClient> clients = new ConcurrentHashMap<>();
    private final Set<UUID> activeSessions = ConcurrentHashMap.newKeySet();

    public ChatService(SessionService sessionService, ChatClientProvider chatClientProvider) {
        this(sessionService, chatClientProvider, ApplicationEventPublisher.noOp(), ContextManager.defaults());
    }

    public ChatService(
            SessionService sessionService,
            ChatClientProvider chatClientProvider,
            ApplicationEventPublisher eventPublisher
    ) {
        this(sessionService, chatClientProvider, eventPublisher, ContextManager.defaults());
    }

    public ChatService(
            SessionService sessionService,
            ChatClientProvider chatClientProvider,
            ApplicationEventPublisher eventPublisher,
            ContextManager contextManager
    ) {
        this.sessionService = Objects.requireNonNull(sessionService, "Session service must not be null");
        this.chatClientProvider = Objects.requireNonNull(chatClientProvider, "Chat client provider must not be null");
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "Event publisher must not be null");
        this.contextManager = Objects.requireNonNull(contextManager, "Context manager must not be null");
        this.conversationCompactor = new ConversationCompactor(this.contextManager);
    }

    /**
     * Sends one user message and appends both sides of the exchange to the session.
     * Failed requests leave the user message in history so the frontend can display
     * the failed turn and allow the user to retry it deliberately.
     */
    public ChatMessage sendMessage(UUID sessionId, String content) throws IOException {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("User message must not be empty");
        }

        if (!activeSessions.add(sessionId)) {
            throw new IllegalStateException("A chat request is already running for this session");
        }

        try {
            ChatSession session = sessionService.getSession(sessionId);
            if (session.mode() != RunMode.CHAT) {
                throw new IllegalStateException("ChatService supports CHAT mode only; current mode is " + session.mode());
            }

            ChatSession sessionWithUserMessage = session.appendMessage(ChatMessage.user(content));

            ChatClient client = clients.computeIfAbsent(
                    sessionWithUserMessage.modelSettings(),
                    settings -> Objects.requireNonNull(
                            chatClientProvider.getClient(settings),
                            "Chat client provider returned null"
                    )
            );

            List<ChatMessage> contextMessages = conversationCompactor.compactChatHistory(
                    sessionId, sessionWithUserMessage.messages(), client, client.model());
            ChatRequest request = new ChatRequest(
                    client.model(),
                    contextMessages,
                    false,
                    List.of()
            );

            // Validate the bounded request before persisting this turn; the session remains usable.
            contextManager.validateRequest(request, "CHAT history");

            sessionService.appendMessage(sessionId, ChatMessage.user(content));
            publish(ChatStartedEvent.now(sessionId));

            ChatResponse response = client.chat(request);
            ChatMessage assistantMessage = validateResponse(response);

            sessionService.appendMessage(sessionId, assistantMessage);
            publish(ChatCompletedEvent.now(sessionId, assistantMessage));
            return assistantMessage;

        } catch (IOException | RuntimeException exception) {
            publish(ChatFailedEvent.now(sessionId, failureReason(exception)));
            throw exception;
        } finally {
            activeSessions.remove(sessionId);
        }
    }

    private ChatMessage validateResponse(ChatResponse response) throws IOException {
        if (response == null || response.message() == null) {
            throw new IOException("Chat provider returned an empty response");
        }

        ChatMessage message = response.message();
        if (!"assistant".equals(message.role())) {
            throw new IOException("Chat provider returned an unexpected message role");
        }

        if (message.toolCalls() != null && !message.toolCalls().isEmpty()) {
            throw new IOException("Tool calls are not allowed in CHAT mode");
        }

        return message;
    }

    private void publish(ApplicationEvent event) {
        try {
            eventPublisher.publish(event);
        } catch (RuntimeException exception) {
            System.getLogger(ChatService.class.getName()).log(
                    System.Logger.Level.WARNING,
                    "Application event listener failed",
                    exception
            );
        }
    }

    private String failureReason(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank()
                ? exception.getClass().getSimpleName()
                : message;
    }
}
