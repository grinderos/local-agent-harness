package harness.execution;

import harness.cancellation.CancellationToken;
import harness.cancellation.TaskCancelledException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ProcessCommandExecutorCancellationTest {

    @TempDir
    Path workspace;

    @Test
    void shouldTerminateRunningProcessAndItsDescendantsWhenCancelled() throws Exception {
        Path childPidFile = workspace.resolve("child.pid");
        CancellationToken token = new CancellationToken();
        ProcessCommandExecutor executor = new ProcessCommandExecutor();
        ExecutorService worker = Executors.newSingleThreadExecutor();
        Future<CommandExecutor.Result> execution = worker.submit(() -> executor.execute(
                javaCommand(BlockingParentMain.class.getName(), childPidFile.toString()),
                workspace,
                Duration.ofMinutes(2),
                token
        ));

        try {
            long waitDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!Files.exists(childPidFile) && System.nanoTime() < waitDeadline) {
                Thread.sleep(20);
            }
            assertTrue(Files.exists(childPidFile), "Parent process did not start its child");
            String rawPid = Files.readString(childPidFile).trim();
            assertFalse(rawPid.isBlank());
            long childPid = Long.parseLong(rawPid);
            assertTrue(ProcessHandle.of(childPid).map(ProcessHandle::isAlive).orElse(false));

            assertTrue(token.cancel("cancel external build"));
            ExecutionException failure = assertThrows(ExecutionException.class,
                    () -> execution.get(10, TimeUnit.SECONDS));
            assertInstanceOf(TaskCancelledException.class, failure.getCause());

            long processExitDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (ProcessHandle.of(childPid).map(ProcessHandle::isAlive).orElse(false)
                    && System.nanoTime() < processExitDeadline) {
                Thread.sleep(20);
            }
            assertFalse(ProcessHandle.of(childPid).map(ProcessHandle::isAlive).orElse(false),
                    "Child JVM survived cancellation of the parent process");
        } finally {
            token.cancel("test cleanup");
            worker.shutdownNow();
            worker.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private static List<String> javaCommand(String className, String... arguments) {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        Path javaExecutable = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java");
        ArrayList<String> command = new ArrayList<>(List.of(
                javaExecutable.toString(), "-cp",
                System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")), className));
        command.addAll(List.of(arguments));
        return List.copyOf(command);
    }

    public static final class BlockingParentMain {
        public static void main(String[] args) throws Exception {
            Process child = new ProcessBuilder(javaCommand(BlockingChildMain.class.getName())).start();
            Files.writeString(Path.of(args[0]), Long.toString(child.pid()));
            while (true) {
                Thread.sleep(1_000);
            }
        }
    }

    public static final class BlockingChildMain {
        public static void main(String[] args) throws InterruptedException {
            while (true) {
                Thread.sleep(1_000);
            }
        }
    }
}
