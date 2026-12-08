package harness;

import harness.agent.Agent;
import harness.api.OllamaClient;
import harness.tools.ListDirectoryTool;
import harness.tools.ToolRegistry;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

public class Main {

    private static final String MODEL = "qwen3.5:9b";

    private static final int MAX_AGENT_ITERATIONS = 20;

    public static void main(String[] args) {
        OllamaClient client = new OllamaClient();
        ToolRegistry toolRegistry = new ToolRegistry(List.of(
                        new ListDirectoryTool(Path.of("F:\\AiProjects"))
                ));

        Agent agent = new Agent(client, toolRegistry, MODEL, MAX_AGENT_ITERATIONS);

        try {
            String response = agent.run(getRequestMessageForChat());

            System.out.println("\n===== Final answer =====");
            System.out.println(response);

        } catch (IOException e) {
            System.out.println("Error during interaction with LLM.");
            e.printStackTrace();
        }
    }

    private static String getRequestMessageForChat() {
        return """
                Посмотри содержимое директории F:\\AiProjects\\java\\local-agent-harness\\src
                с помощью инструмента list_directory.
                После получения результата расскажи, что в ней находится.
                Если там есть еще папки, провались в них и посмотри список файлов.
                Подсчитай, сколько всего файлов лежит в указанной директории и её поддиректориях.
                """;
    }
}