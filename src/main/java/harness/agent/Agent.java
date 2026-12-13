package harness.agent;

import harness.agent.planning.AgentPlan;
import harness.api.ChatClient;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.FunctionCall;
import harness.model.ToolCall;
import harness.tools.ToolRegistry;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Управление циклом работы LLM
 */
public class Agent {

    private final ChatClient client;
    private final ToolRegistry toolRegistry;
    private final String model;
    private final int maxIterations;

    public Agent(ChatClient client, ToolRegistry toolRegistry, String model, int maxIterations) {
        this.client = Objects.requireNonNull(client);
        this.toolRegistry = Objects.requireNonNull(toolRegistry);
        this.model = Objects.requireNonNull(model);

        if (maxIterations <= 0) {
            throw new IllegalArgumentException("maxIterations must be greater than zero");
        }
        this.maxIterations = maxIterations;
    }

    /**
     * Запускает агента для выполнения пользовательской задачи.
     *
     * @param userMessage пользовательская задача
     * @return финальный ответ модели
     */
    public String run(String userMessage) throws IOException {
        return run(userMessage, null);
    }

    /**
     * Запускает агента с предварительно сформированным планом.
     */
    public String run(String userMessage, AgentPlan plan) throws IOException {

        if (userMessage == null || userMessage.isBlank()) {
            throw new IllegalArgumentException("User message must not be empty");
        }

        System.out.printf("Call Agent: model=%s; tools:%s; max iterations=%s\n", model, toolRegistry.getDefinitions(), maxIterations);

        String initialMessage = userMessage;

        if (plan != null) {
            initialMessage += """
                Execution plan generated before execution:
                %s
                
                Follow the plan in the specified order.
                If you discover that a step needs adjustment,
                use your judgment while keeping the original task as the goal.
                """.formatted(plan.toPromptText());
        }

        System.out.println("\nRequest to agent:\n'''\n" + initialMessage + "\n'''");
        // Создаём историю текущего диалога.
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(ChatMessage.user(initialMessage));

        // Запускаем Agent Loop.
        for (int iteration = 1; iteration <= maxIterations; iteration++) {
            System.out.printf("Agent iteration: %d/%d%n", iteration, maxIterations);
            // Отправляем модели всю накопленную историю.
            ChatRequest request = new ChatRequest(model, messages, false, toolRegistry.getDefinitions());
            ChatMessage assistantMessage = client.chat(request).message();

            // Сохраняем ответ модели в истории.
            messages.add(assistantMessage);

            List<ToolCall> toolCalls = assistantMessage.toolCalls();

            // Если модель не запросила инструменты,
            // считаем её ответ финальным.
            if (toolCalls == null || toolCalls.isEmpty()) {
                return assistantMessage.content();
            }

            // Не выполняем новые инструменты, если лимит обращений
            // к модели уже достигнут: результат некому обработать.
            if (iteration == maxIterations) {
                return "Agent stopped: maximum number of iterations reached before executing the requested tools.";
            }

            // Выполняем запрошенные инструменты.
            for (ToolCall toolCall : toolCalls) {

                String result = executeToolCall(toolCall);

                // Добавляем результат исполнения в историю.
                messages.add(ChatMessage.tool(toolCall.function().name(), toolCall.id(), result));
            }
            System.out.println();
        }

        // Сюда выполнение дойти не должно.
        throw new IllegalStateException("Agent finished unexpectedly");
    }

    /**
     * Выполняет один запрошенный моделью инструмент.
     */
    private String executeToolCall(ToolCall toolCall) {

        if (toolCall == null || toolCall.function() == null) {
            throw new IllegalArgumentException("Invalid tool call received from LLM");
        }

        FunctionCall function = toolCall.function();

        if (function.name() == null || function.name().isBlank()) {
            throw new IllegalArgumentException("Tool name must not be empty");
        }

        try {
            System.out.printf("Executing tool: id=%s, name=%s, arguments=%s\n", toolCall.id(), function.name(), function.arguments());
            return toolRegistry.execute(toolCall);

        } catch (RuntimeException e) {
            // Ошибка исполнения инструмента становится его результатом.
            String errorMessage = e.getMessage() != null
                    ? e.getMessage()
                    : e.getClass().getSimpleName();

            return "Tool execution failed: " + errorMessage;
        }
    }
}