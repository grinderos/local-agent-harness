package harness.calibration;

import harness.model.ChatMessage;
import harness.model.ChatRequest;
import harness.model.FunctionCall;
import harness.model.FunctionDefinition;
import harness.model.ToolCall;
import harness.model.ToolDefinition;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Representative, deterministic requests used to measure the model's prompt token density. */
public final class ContextCalibrationSampleFactory {

    private ContextCalibrationSampleFactory() {
    }

    public static List<Sample> create(String model) {
        return List.of(
                new Sample("russian-english-prose", proseRequest(model)),
                new Sample("java-source", javaRequest(model)),
                new Sample("json-and-logs", jsonRequest(model)),
                new Sample("conversation-history", historyRequest(model)),
                new Sample("tools-and-tool-results", toolRequest(model)),
                new Sample("mixed-coding-task", mixedRequest(model))
        );
    }

    private static ChatRequest proseRequest(String model) {
        String paragraph = """
                Проведи анализ изменения конфигурации сервиса. Сравни ожидаемое поведение с фактическим, """
                + """
                не делай предположений о содержимом файлов, отделяй подтверждённые наблюдения от гипотез. """
                + """
                For each finding, explain the impact, show the smallest relevant evidence, and suggest a """
                + """
                narrowly scoped correction. Preserve public API contracts and avoid unrelated refactoring. """;
        String content = "Подготовь технический отчёт по задаче ниже.\n\n" + repeat(paragraph + "\n\n", 45)
                + "В конце перечисли риски, которые нельзя подтвердить без запуска тестов.";
        return request(model, List.of(
                system("Ты — инженерный помощник. Отвечай по-русски, не выдумывай результаты проверок."),
                ChatMessage.user(content)
        ), List.of());
    }

    private static ChatRequest javaRequest(String model) {
        String source = """
                package demo.service;

                import java.math.BigDecimal;
                import java.util.Objects;

                public final class PaymentCalculator {
                    public BigDecimal calculate(BigDecimal amount, BigDecimal taxRate) {
                        Objects.requireNonNull(amount, "amount");
                        Objects.requireNonNull(taxRate, "taxRate");
                        if (amount.signum() < 0 || taxRate.signum() < 0) {
                            throw new IllegalArgumentException("Values must not be negative");
                        }
                        return amount.add(amount.multiply(taxRate));
                    }
                }
                """;
        String content = "Проверь этот Java-код, включая граничные случаи, контракты и качество тестов.\n\n"
                + repeat(source + "\n// Additional service implementation and test fixture\n", 24);
        return request(model, List.of(
                system("Ты анализируешь Java 25 и Spring Boot. Не меняй поведение без обоснования."),
                ChatMessage.user(content)
        ), List.of());
    }

    private static ChatRequest jsonRequest(String model) {
        StringBuilder json = new StringBuilder("{\n  \"services\": [\n");
        for (int i = 0; i < 36; i++) {
            json.append("    {\"name\":\"service-").append(i)
                    .append("\",\"enabled\":true,\"timeoutMs\":3000,\"retries\":2,")
                    .append("\"labels\":{\"environment\":\"test\",\"region\":\"eu-west\"},")
                    .append("\"properties\":{\"featureA\":true,\"featureB\":false,\"maxBatch\":128}}");
            json.append(i == 35 ? "\n" : ",\n");
        }
        json.append("  ]\n}\n");
        String log = "2026-12-24T10:15:30.123Z INFO request accepted traceId=abc123 durationMs=17\n"
                + "2026-12-24T10:15:30.140Z WARN retry scheduled attempt=2 reason=upstream-timeout\n";
        return request(model, List.of(
                system("Проверяй JSON как конфигурацию: типы, обязательные поля, совместимость."),
                ChatMessage.user("Найди потенциальные проблемы в JSON и логах.\n" + json + repeat(log, 35))
        ), List.of());
    }

    private static ChatRequest historyRequest(String model) {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(system("Ты продолжаешь задачу после исследования. Учитывай историю, но перепроверяй меняющиеся факты."));
        messages.add(ChatMessage.user("Найди причину сбоя Maven-тестов и предложи минимальное исправление."));
        messages.add(ChatMessage.assistant("Сначала проверю конфигурацию сборки и связанные тесты."));
        ToolDefinition readFile = readFileTool();
        for (int i = 0; i < 14; i++) {
            String path = "src/main/java/demo/service/PaymentService" + i + ".java";
            messages.add(assistantToolCall("read-" + i, "read_file", Map.of("path", path)));
            messages.add(ChatMessage.tool("read_file", "read-" + i,
                    "package demo.service;\n\npublic class PaymentService" + i + " {\n"
                            + repeat("    // Business rule and validation branch " + i + "\n", 18)
                            + "}\n"));
            messages.add(ChatMessage.assistant("Файл " + path + " прочитан; проверю его зависимости и поведение."));
        }
        messages.add(ChatMessage.user("Сформируй краткий вывод по найденным несоответствиям."));
        return request(model, messages, List.of(readFile));
    }

    private static ChatRequest toolRequest(String model) {
        List<ToolDefinition> tools = List.of(
                readFileTool(),
                new ToolDefinition("function", new FunctionDefinition(
                        "search_in_files", "Search supported text files recursively for a literal substring.",
                        Map.of("type", "object", "properties", Map.of(
                                "path", Map.of("type", "string"),
                                "query", Map.of("type", "string"),
                                "caseSensitive", Map.of("type", "boolean")),
                                "required", List.of("path", "query")))),
                new ToolDefinition("function", new FunctionDefinition(
                        "apply_patch", "Apply a minimal patch after checking the exact old text.",
                        Map.of("type", "object", "properties", Map.of(
                                "path", Map.of("type", "string"),
                                "oldText", Map.of("type", "string"),
                                "newText", Map.of("type", "string")),
                                "required", List.of("path", "oldText", "newText")))),
                new ToolDefinition("function", new FunctionDefinition(
                        "maven", "Run a requested Maven goal and return the build result.",
                        Map.of("type", "object", "properties", Map.of(
                                "goal", Map.of("type", "string"),
                                "testClass", Map.of("type", "string")),
                                "required", List.of("goal"))))
        );

        List<ChatMessage> messages = List.of(
                system("Use tools only for the stated task. Do not edit files outside the approved scope."),
                ChatMessage.user("Проведи ограниченное исследование persistence слоя, затем запусти целевой тест."),
                assistantToolCall("call-read", "read_file", Map.of("path", "src/main/java/harness/persistence/session/JsonSessionRepository.java")),
                ChatMessage.tool("read_file", "call-read", repeat("Repository reads and validates the JSON snapshot.\n", 70)),
                assistantToolCall("call-search", "search_in_files", Map.of("path", "src/main/java", "query", "schemaVersion")),
                ChatMessage.tool("search_in_files", "call-search", repeat("JsonSessionRepository.java: schemaVersion is read and validated.\n", 45)),
                assistantToolCall("call-maven", "maven", Map.of("goal", "test", "testClass", "JsonSessionRepositoryTest")),
                ChatMessage.tool("maven", "call-maven", repeat("Tests run: 18, Failures: 0, Errors: 0, Skipped: 0\n", 18)),
                ChatMessage.assistant("Исследование завершено. Все изменения ограничены согласованным набором файлов.")
        );
        return request(model, messages, tools);
    }

    private static ChatRequest mixedRequest(String model) {
        String java = "public Optional<User> findActive(String id) {\n"
                + "    return repository.findById(id).filter(User::isActive);\n}\n";
        String yaml = "spring:\n  application:\n    name: payment-service\n  datasource:\n    hikari:\n      maximum-pool-size: 16\n";
        String stack = "java.lang.IllegalStateException: transaction already completed\n"
                + "  at demo.persistence.UnitOfWork.commit(UnitOfWork.java:81)\n"
                + "  at demo.service.PaymentService.create(PaymentService.java:54)\n";
        String content = "Сопоставь Java, YAML и stack trace. Не считай повторяющиеся фрагменты доказательством.\n\n"
                + repeat("Java:\n" + java + "YAML:\n" + yaml + "Log:\n" + stack + "\n", 48);
        return request(model, List.of(
                system("Соблюдай минимальный scope. Для каждого вывода укажи источник и степень уверенности."),
                ChatMessage.user(content)
        ), List.of(readFileTool()));
    }

    private static ChatRequest request(String model, List<ChatMessage> messages, List<ToolDefinition> tools) {
        return new ChatRequest(model, messages, false, tools);
    }

    private static ChatMessage system(String content) {
        return new ChatMessage("system", content, null, null, null, null);
    }

    private static ChatMessage assistantToolCall(String id, String name, Map<String, Object> arguments) {
        return new ChatMessage("assistant", null, null, null, null,
                List.of(new ToolCall(id, new FunctionCall(0, name, arguments))));
    }

    private static ToolDefinition readFileTool() {
        return new ToolDefinition("function", new FunctionDefinition(
                "read_file", "Read a UTF-8 text file from the workspace.",
                Map.of("type", "object", "properties", Map.of("path", Map.of("type", "string")),
                        "required", List.of("path"))));
    }

    private static String repeat(String value, int count) {
        StringBuilder result = new StringBuilder(value.length() * count);
        for (int i = 0; i < count; i++) {
            result.append(value);
        }
        return result.toString();
    }

    public record Sample(String name, ChatRequest request) {
    }
}
