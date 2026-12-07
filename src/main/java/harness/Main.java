package harness;

import harness.api.OllamaClient;
import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.ChatResponse;
import harness.model.FunctionCall;
import harness.model.FunctionDefinition;
import harness.model.ToolCall;
import harness.model.ToolDefinition;
import harness.tools.ToolExecutor;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class Main {

    public static final String MODEL = "qwen3.5:9b";

    public static void main(String[] args) {
        OllamaClient client = new OllamaClient();

        // 1. Описываем параметры инструмента через JSON Schema
        ToolDefinition listDirectory = getListDirectory();
        List<ToolDefinition> tools = List.of(listDirectory);
        String mess = getRequestMessageForChat();

        // 2. Создаём историю диалога.
        List<ChatMessage> messages = new ArrayList<>();

        messages.add(ChatMessage.user(mess));

        // 3. Отправляем первый запрос модели.
        ChatRequest request = new ChatRequest(MODEL, messages, false, tools);

        ChatResponse response = null;
        try {
            response = client.chat(request);
        } catch (IOException e) {
            System.out.println("Error during getting response from LLM.");
            e.printStackTrace();
            return;
        }

        List<ToolCall> toolCalls = response.message().toolCalls();

        // Модель могла ответить обычным текстом, не вызывая инструмент.
        if (toolCalls == null || toolCalls.isEmpty()) {
            System.out.println(response.message().content());
            return;
        }

        // 4. Создаём исполнителя инструментов.
        ToolExecutor executor = new ToolExecutor(Path.of("F:\\AiProjects"));

        // 5. Сохраняем ответ ассистента с tool_calls в истории.
        messages.add(response.message());

        // 6. Выполняем запрошенные инструменты.
        for (ToolCall toolCall : toolCalls) {
            FunctionCall function = toolCall.function();

            System.out.println("Executing tool: " + function.name());
            System.out.println("Arguments: " + function.arguments());

            String result;
            try {
                result = executor.execute(toolCall);
            } catch (RuntimeException e) {
                // Возвращаем модели информацию об ошибке,
                // чтобы она могла учесть её при формировании ответа.
                result = "Tool execution failed: " + e.getMessage();
            }

            System.out.println("Tool result:\n" + result);

            // 7. Добавляем результат инструмента в историю.
            messages.add(ChatMessage.tool(function.name(), result));
        }

        // 8. Отправляем модели продолжение диалога с результатами инструментов.
        ChatRequest followUpRequest = new ChatRequest(MODEL, messages, false, tools);

        ChatResponse finalResponse = null;
        try {
            finalResponse = client.chat(followUpRequest);
        } catch (IOException e) {
            System.out.println("Error during getting response from LLM.");
            e.printStackTrace();
            return;
        }

        // 9. Выводим итоговый ответ модели.
        System.out.println("\nFinal answer:");
        System.out.println(finalResponse.message().content());
    }

    static ToolDefinition getListDirectory() {
        Map<String, Object> parameters = Map.of(
                "type", "object",
                "properties", Map.of(
                        "path", Map.of(
                                "type", "string",
                                "description", "Absolute directory path"
                        )
                ),
                "required", List.of("path")
        );

        // 2. Создаём описание функции
        return new ToolDefinition(
                "function",
                new FunctionDefinition(
                        "list_directory",
                        "List files and directories at the specified path",
                        parameters
                )
        );
    }

    private static String getRequestMessageForChat() {
        return """
                Вызови инструмент list_directory для пути F:\\AiProjects\\java\\order-service.
                Не пытайся самостоятельно перечислять файлы.
                """;
    }
}