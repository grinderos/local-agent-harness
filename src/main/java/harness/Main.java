package harness;

import harness.agent.Agent;
import harness.api.ChatClient;
import harness.api.OllamaClient;
import harness.api.PolyStrataClient;
import harness.execution.CommandExecutor;
import harness.execution.ProcessCommandExecutor;
import harness.tools.ToolRegistry;
import harness.tools.building.MavenTool;
import harness.tools.files.read.ListDirectoryTool;
import harness.tools.files.read.ReadFileTool;
import harness.tools.files.read.SearchFilesTool;
import harness.tools.files.read.SearchInFilesTool;
import harness.tools.files.write.ApplyPatchTool;
import harness.tools.files.write.CreateFileTool;
import harness.tools.files.write.DeleteFileTool;
import harness.tools.files.write.WriteFileTool;
import harness.tools.git.GitDiffTool;
import harness.tools.git.GitStatusTool;
import harness.workspace.WorkspacePathResolver;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Scanner;

public class Main {

    private static final int MAX_AGENT_ITERATIONS = 50;
    private static final String WORKSPACE_ROOT = "F:\\AiProjects\\java\\order-service";
    private static final Map<String, ChatClient> CLIENTS = Map.of(
            "ollama", new OllamaClient(),
            "polystrata", new PolyStrataClient());


    public static void main(String[] args) {
        ChatClient client = CLIENTS.get("polystrata");

        WorkspacePathResolver pathResolver = new WorkspacePathResolver(Path.of(WORKSPACE_ROOT));
        CommandExecutor commandExecutor = new ProcessCommandExecutor();
        // Подтверждение удаления выполняется человеком через консоль.
        Scanner scanner = new Scanner(System.in);

        //Отложенный вызов подтверждения удаления через лямбду. Будет исполнен, если потребуется
        DeleteFileTool.DeletionApproval deletionApproval = relativePath -> confirmDeletion(scanner, relativePath);

        // Регистрируем инструменты исследования и изменения файлов.
        ToolRegistry toolRegistry = new ToolRegistry(
                List.of(
                        // Исследование проекта
                        new ListDirectoryTool(pathResolver),
                        new ReadFileTool(pathResolver),
                        new SearchFilesTool(pathResolver),
                        new SearchInFilesTool(pathResolver),

                        // Создание и изменение файлов
                        new CreateFileTool(pathResolver),
                        new WriteFileTool(pathResolver),
                        new ApplyPatchTool(pathResolver),

                        // Удаление с подтверждением пользователя
                        new DeleteFileTool(pathResolver, deletionApproval),

                        // Сборка и проверка проекта
                        new MavenTool(pathResolver, commandExecutor),
                        new GitStatusTool(pathResolver, commandExecutor),
                        new GitDiffTool(pathResolver, commandExecutor)
                )
        );

        Agent agent = new Agent(client, toolRegistry, client.model(), MAX_AGENT_ITERATIONS);

        try {
            String response = agent.run(getRequestMessageForChat());

            System.out.println("\n===== Final answer =====");
            System.out.println(response);

        } catch (IOException e) {
            System.out.println("Error during interaction with LLM.");
            e.printStackTrace();
        }
    }

    /**
     * Запрашивает подтверждение удаления файла у пользователя.
     * Подтверждение принимается только при вводе точного слова DELETE.
     */
    private static boolean confirmDeletion(Scanner scanner, String relativePath) {
        System.out.println();
        System.out.println("========================================");
        System.out.println("AGENT REQUESTS FILE DELETION");
        System.out.println("File: " + relativePath);
        System.out.println("========================================");
        System.out.print("Enter DELETE to confirm: ");

        if (!scanner.hasNextLine()) {
            System.out.println("No confirmation received. Deletion cancelled.");
            return false;
        }

        String confirmation = scanner.nextLine().trim();

        return "DELETE".equals(confirmation);
    }

    private static String getRequestMessageForChat() {
        return """
                Проверь текущее состояние Git-репозитория.
                Используй инструменты:
                1. git_status — получить текущую ветку и список изменений.
                2. git_diff — изучить staged и unstaged изменения.
                Ничего не изменяй в проекте.
                Не выполняй git add, commit, checkout или reset.
                Подготовь отчёт:
                1. Текущая ветка.
                2. Какие файлы изменены, добавлены или удалены.
                3. Какие изменения находятся в staged.
                4. Какие изменения находятся в unstaged.
                5. Есть ли untracked-файлы.
                Не делай выводов о содержимом untracked-файлов:
                git diff их не показывает.
                """;
    }
}
