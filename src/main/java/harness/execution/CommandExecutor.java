package harness.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/**
 * Контракт для запуска внешних процессов.
 */
public interface CommandExecutor {

    /**
     * Запускает команду в указанной директории.
     *
     * @param command команда и её аргументы
     * @param workingDirectory рабочая директория процесса
     * @param timeout максимальное время выполнения
     */
    Result execute(List<String> command, Path workingDirectory, Duration timeout) throws IOException, InterruptedException;

    /**
     * Результат выполнения внешнего процесса.
     */
    record Result(int exitCode, String output, boolean timedOut, boolean outputTruncated) {
        public Result {
            output = output == null ? "" : output;
        }
    }
}
