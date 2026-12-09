package harness.workspace;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;

public class WorkspacePathResolver {

    private final Path workspaceRoot;

    public Path getWorkspaceRoot() {
        return workspaceRoot;
    }

    public WorkspacePathResolver(Path workspaceRoot) {
        Objects.requireNonNull(workspaceRoot, "Workspace root must not be null");

        try {
            this.workspaceRoot = workspaceRoot.toRealPath();

            if (!Files.isDirectory(this.workspaceRoot)) {
                throw new IllegalArgumentException("Workspace root is not a directory: " + workspaceRoot);
            }

        } catch (IOException e) {
            throw new UncheckedIOException("Cannot resolve workspace root: " + workspaceRoot, e);
        }
    }

    /**
     * Преобразует переданный путь в абсолютный канонический путь
     * и проверяет, что он находится внутри рабочей директории.
     * Поддерживает как абсолютные, так и относительные пути.
     */
    public Path resolveExisting(String requestedPath) {

        if (requestedPath == null || requestedPath.isBlank()) {
            throw new IllegalArgumentException("Path must not be empty");
        }
        try {
            Path requested = Path.of(requestedPath);
            Path candidate = requested.isAbsolute()
                    ? requested
                    : workspaceRoot.resolve(requested);

            Path resolved = candidate.toRealPath();

            if (!resolved.startsWith(workspaceRoot)) {
                throw new SecurityException("Access outside workspace is not allowed: " + requestedPath);
            }
            return resolved;

        } catch (InvalidPathException e) {
            throw new IllegalArgumentException("Invalid path: " + requestedPath, e);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot resolve path: " + requestedPath, e);
        }
    }

    /**
     * Разрешает путь нового файла, который ещё не существует.
     * <p>
     * Родительская директория должна существовать.
     * Проверка выполняется по реальному пути родительской директории,
     * поэтому символическая ссылка за пределы workspace не позволит
     * обойти ограничение.
     */
    public Path resolveForCreation(String requestedPath) {

        if (requestedPath == null || requestedPath.isBlank()) {
            throw new IllegalArgumentException("Path must not be empty");
        }

        try {
            Path requested = Path.of(requestedPath);

            Path candidate = requested.isAbsolute()
                    ? requested
                    : workspaceRoot.resolve(requested);

            Path resolved = normalizeAndResolvePath(requestedPath, candidate);

            if (!resolved.startsWith(workspaceRoot)) {
                throw new SecurityException("Access outside workspace is not allowed: " + requestedPath);
            }

            return resolved;

        } catch (InvalidPathException e) {
            throw new IllegalArgumentException("Invalid path: " + requestedPath, e);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot resolve parent directory for path: " + requestedPath, e);
        }
    }

    private Path normalizeAndResolvePath(String requestedPath, Path candidate) throws IOException {
        Path normalizedCandidate = candidate.toAbsolutePath().normalize();

        Path fileName = normalizedCandidate.getFileName();
        Path parent = normalizedCandidate.getParent();

        if (parent == null || fileName == null) {
            throw new IllegalArgumentException("Path must point to a file: " + requestedPath);
        }

        // Сначала проверяем логическое расположение пути.
        // Это позволяет отклонить внешний путь, даже если его родитель
        // ещё не существует.
        if (!normalizedCandidate.startsWith(workspaceRoot)) {
            throw new SecurityException("Access outside workspace is not allowed: " + requestedPath);
        }

        // Проверяем реальное расположение родительской директории.
        // Это необходимо для защиты от символических ссылок.
        Path resolvedParent = parent.toRealPath();

        if (!resolvedParent.startsWith(workspaceRoot)) {
            throw new SecurityException("Access outside workspace is not allowed: " + requestedPath);
        }

        return resolvedParent.resolve(fileName);
    }
}
