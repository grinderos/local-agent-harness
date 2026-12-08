package harness;

import harness.agent.Agent;
import harness.api.OllamaClient;
import harness.model.FunctionDefinition;
import harness.model.ToolDefinition;
import harness.tools.ToolExecutor;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public class Main {

    private static final String MODEL = "qwen3.5:9b";

    private static final int MAX_AGENT_ITERATIONS = 20;

    public static void main(String[] args) {

        OllamaClient client = new OllamaClient();

        ToolDefinition listDirectory = getListDirectory();

        List<ToolDefinition> tools = List.of(listDirectory);

        ToolExecutor executor = new ToolExecutor(
                Path.of("F:\\AiProjects")
        );

        Agent agent = new Agent(client, executor, tools, MODEL, MAX_AGENT_ITERATIONS);

        try {
            String response = agent.run(getRequestMessageForChat());

            System.out.println("\n===== Final answer =====");
            System.out.println(response);

        } catch (IOException e) {
            System.out.println("Error during interaction with LLM.");
            e.printStackTrace();
        }
    }

    private static ToolDefinition getListDirectory() {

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
                Посмотри содержимое директории F:\\AiProjects\\java\\local-agent-harness\\src
                с помощью инструмента list_directory.
                После получения результата расскажи, что в ней находится.
                Если там есть еще папки, провались в них и посмотри список файлов.
                """;
    }
}