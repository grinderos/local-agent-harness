package harness;

import harness.agent.Agent;
import harness.agent.planning.TaskPlanner;
import harness.api.ChatClient;
import harness.api.OllamaClient;
import harness.api.PolyStrataClient;
import harness.application.approval.ApprovalHandler;
import harness.application.task.AgentTaskResult;
import harness.application.task.AgentTaskService;
import harness.console.approval.ConsoleApprovalHandler;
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

        Scanner scanner = new Scanner(System.in);
        ApprovalHandler approvalHandler = new ConsoleApprovalHandler(scanner, System.out);

        ToolRegistry toolRegistry = new ToolRegistry(
                List.of(
                        new ListDirectoryTool(pathResolver),
                        new ReadFileTool(pathResolver),
                        new SearchFilesTool(pathResolver),
                        new SearchInFilesTool(pathResolver),
                        new CreateFileTool(pathResolver),
                        new WriteFileTool(pathResolver),
                        new ApplyPatchTool(pathResolver),
                        DeleteFileTool.withApprovalHandler(pathResolver, approvalHandler),
                        new MavenTool(pathResolver, commandExecutor, approvalHandler),
                        new GitStatusTool(pathResolver, commandExecutor),
                        new GitDiffTool(pathResolver, commandExecutor)
                )
        );

        Agent agent = new Agent(client, toolRegistry, client.model(), MAX_AGENT_ITERATIONS);
        TaskPlanner planner = new TaskPlanner(client, client.model());
        AgentTaskService agentTaskService = new AgentTaskService(planner, agent, approvalHandler);

        try {
            String task = getRequestMessageForChat();
            AgentTaskResult result = agentTaskService.executeTask(task);

            if (result.status() == AgentTaskResult.Status.PLAN_REJECTED) {
                System.out.println("Plan was not approved. Agent execution was not started.");
                return;
            }

            System.out.println("\n===== Final answer =====");
            System.out.println(result.response().orElse("The agent returned no final text response."));
        } catch (IOException exception) {
            System.out.println("Error during agent task.");
            exception.printStackTrace();
        }
    }

    private static String getRequestMessageForChat() {
        return """
                Я пишу тебе запрос просто как к чату. Ты помнишь, какой проект ты изучал в предыдущем запросе?
                """;
    }
}
