package harness.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import harness.model.ChatRequest;
import harness.model.ChatResponse;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * HTTP-взаимодействие с LLM
 */
public class OllamaClient implements ChatClient {

    private static final URI CHAT_ENDPOINT = URI.create("http://localhost:11434/api/chat");
    private static final String MODEL = "qwen3.5:9b";

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public OllamaClient() {
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();

        this.objectMapper = new ObjectMapper();
    }

    @Override
    public String model() {
        return MODEL;
    }

    @Override
    public ChatResponse chat(ChatRequest request) throws IOException {

        // 1. Превращаем Java-объект в JSON
        String requestBody = objectMapper.writeValueAsString(request);

        // 2. Формируем HTTP-запрос
        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(CHAT_ENDPOINT)
                .timeout(Duration.ofMinutes(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        requestBody,
                        StandardCharsets.UTF_8
                ))
                .build();

        // 3. Отправляем запрос и получаем ответ
        HttpResponse<String> httpResponse;

        try {
            httpResponse = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Ollama request was interrupted", e);
        }

        // 4. Проверяем HTTP-статус
        if (httpResponse.statusCode() < 200
            || httpResponse.statusCode() >= 300) {
            throw new IOException("Ollama returned HTTP " + httpResponse.statusCode() + ": " + httpResponse.body());
        }

        // 5. Превращаем JSON в Java-объект
        return objectMapper.readValue(httpResponse.body(), ChatResponse.class);
    }
}
