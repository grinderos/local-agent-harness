
package harness.tools.files.write;

import harness.model.FunctionDefinition;
import harness.model.ToolDefinition;
import harness.tools.AgentTool;
import harness.workspace.WorkspacePathResolver;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Удаляет один файл внутри workspace.
 *
 * Удаление разрешается только после подтверждения,
 * полученного от приложения-хоста, а не от LLM.
 */
public class DeleteFileTool implements AgentTool {

    private static final ToolDefinition DEFINITION =
            new ToolDefinition(
                    "function",
                    new FunctionDefinition(
                            "delete_file",
                            "Delete one regular file inside the workspace. " +
                            "Directories and symbolic links cannot be deleted. " +
                            "Deletion always requires approval from the host application.",
                            Map.of(
                                    "type", "object",
                                    "properties", Map.of(
                                            "path", Map.of(
                                                    "type", "string",
                                                    "description", "Path of the file to delete"
                                            )
                                    ),
                                    "required", List.of("path")
                            )
                    )
            );

    private final WorkspacePathResolver pathResolver;
    private final DeletionApproval deletionApproval;

    /**
     * Контракт подтверждения удаления.
     *
     * Реализацию предоставляет приложение-хост.
     * LLM не может передать подтверждение через аргументы инструмента.
     */
    @FunctionalInterface
    public interface DeletionApproval {

        /**
         * @param relativePath путь относительно workspace
         * @return true, если пользователь разрешил удаление
         */
        boolean confirm(String relativePath);
    }

    public DeleteFileTool(WorkspacePathResolver pathResolver, DeletionApproval deletionApproval) {
        this.pathResolver = Objects.requireNonNull(pathResolver, "Path resolver must not be null");
        this.deletionApproval = Objects.requireNonNull(deletionApproval, "Deletion approval must not be null");
    }

    @Override
    public ToolDefinition definition() {
        return DEFINITION;
    }

    @Override
    public String execute(Map<String, Object> arguments) {

        String requestedPath = getRequiredString(arguments, "path");

        // Не разрешаем удалять символические ссылки
        // и обращаться к файлам через символические ссылки в пути.
        rejectSymbolicLinks(requestedPath);

        // Проверяем существование файла и принадлежность workspace.
        Path file = pathResolver.resolveExisting(requestedPath);

        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("Path is not a regular file: " + requestedPath);
        }

        String relativePath = getRelativePath(file);

        // Подтверждение получает приложение-хост.
        // Отказ не приводит к изменению файла.
        if (!deletionApproval.confirm(relativePath)) {
            return "Deletion cancelled by user: " + relativePath;
        }

        try {
            Files.delete(file);

            return "File deleted successfully: " + relativePath;

        } catch (IOException e) {
            throw new UncheckedIOException("Failed to delete file: " + requestedPath, e);
        }
    }

    private String getRequiredString(Map<String, Object> arguments, String name) {
        Object value = arguments == null ? null : arguments.get(name);

        if (!(value instanceof String stringValue) || stringValue.isBlank()) {
            throw new IllegalArgumentException("Tool argument '" + name + "' must be a non-empty string");
        }

        return stringValue;
    }

    /**
     * Проверяет лексический путь до вызова resolveExisting().
     *
     * resolveExisting() возвращает реальный путь и разрешает
     * символические ссылки. Для удаления это нежелательно:
     * иначе переданный путь к ссылке может привести к удалению
     * файла, на который она указывает.
     */
    private void rejectSymbolicLinks(String requestedPath) {

        try {
            Path requested = Path.of(requestedPath);

            Path candidate = requested.isAbsolute()
                    ? requested
                    : pathResolver.getWorkspaceRoot().resolve(requested);

            Path normalized = candidate.toAbsolutePath().normalize();
            Path workspaceRoot = pathResolver.getWorkspaceRoot();

            if (!normalized.startsWith(workspaceRoot)) {
                throw new SecurityException("Access outside workspace is not allowed: " + requestedPath);
            }

            // Проверяем каждый компонент пути, включая родительские директории.
            Path current = workspaceRoot;

            for (Path part : workspaceRoot.relativize(normalized)) {
                current = current.resolve(part);

                if (Files.isSymbolicLink(current)) {
                    throw new IllegalArgumentException("Symbolic links cannot be deleted: " + requestedPath);
                }
            }

        } catch (InvalidPathException e) {
            throw new IllegalArgumentException("Invalid path: " + requestedPath, e);
        }
    }

    private String getRelativePath(Path file) {
        return pathResolver.getWorkspaceRoot()
                .relativize(file)
                .toString()
                .replace('\\', '/');
    }
}
