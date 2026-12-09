package harness;

import harness.agent.Agent;
import harness.api.OllamaClient;
import harness.tools.ListDirectoryTool;
import harness.tools.ReadFileTool;
import harness.tools.SearchFilesTool;
import harness.tools.SearchInFilesTool;
import harness.tools.ToolRegistry;
import harness.workspace.WorkspacePathResolver;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

public class Main {

    private static final String MODEL = "qwen3.5:9b";
    private static final int MAX_AGENT_ITERATIONS = 20;
    private static final String WORKSPACE_ROOT = "F:\\AiProjects\\java\\local-agent-harness";

    public static void main(String[] args) {
        OllamaClient client = new OllamaClient();
        // Корневая директория, доступная агенту.
        WorkspacePathResolver pathResolver = new WorkspacePathResolver(Path.of(WORKSPACE_ROOT));

        // Регистрируем инструменты.
        ToolRegistry toolRegistry = new ToolRegistry(
                List.of(
                        new ListDirectoryTool(pathResolver),
                        new ReadFileTool(pathResolver),
                        new SearchFilesTool(pathResolver),
                        new SearchInFilesTool(pathResolver)
                )
        );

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
        return String.format(
                """
                        Найди строку THIS_TEXT_DOES_NOT_EXIST_123
                        исключительно в директории src/main/java/harness/agent.
                        Используй search_in_files.
                        Не вызывай другие инструменты.
                        """, getParams());
    }

    private static Object[] getParams() {
        List<Object> list = List.of(WORKSPACE_ROOT);
        return list.toArray();
    }
}
