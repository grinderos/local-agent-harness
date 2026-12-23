package harness.application.session;

import harness.application.task.TaskSnapshot;
import harness.config.AppConfig;
import harness.config.ModelProvider;
import harness.config.ModelSettings;
import harness.config.RunMode;
import harness.persistence.session.InMemorySessionRepository;
import harness.persistence.task.InMemoryTaskRepository;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SessionDeletionServiceTest {

    @Test
    void shouldDeleteSessionTogetherWithItsTaskHistoryAndKeepOtherSessions() {
        InMemorySessionRepository sessions = new InMemorySessionRepository();
        InMemoryTaskRepository tasks = new InMemoryTaskRepository();
        AppConfig config = AppConfig.fromEnvironment(Map.of(), Path.of("."));
        SessionService sessionService = new SessionService(sessions, config);

        ChatSession target = sessionService.createSession(RunMode.AGENT);
        ChatSession other = sessionService.createSession(RunMode.PLAN);
        TaskSnapshot targetTask = TaskSnapshot.create(target.id(), RunMode.AGENT, "Target task");
        TaskSnapshot otherTask = TaskSnapshot.create(other.id(), RunMode.PLAN, "Other task");
        tasks.save(targetTask);
        tasks.save(otherTask);

        SessionDeletionService deletionService = new SessionDeletionService(sessions, tasks, ignored -> false);
        SessionDeletionService.DeletionResult result = deletionService.deleteSession(target.id());

        assertEquals(target.id(), result.sessionId());
        assertEquals(1, result.deletedTaskCount());
        assertTrue(sessions.findById(target.id()).isEmpty());
        assertTrue(tasks.findBySessionId(target.id()).isEmpty());
        assertTrue(sessions.findById(other.id()).isPresent());
        assertEquals(1, tasks.findBySessionId(other.id()).size());
    }

    @Test
    void shouldRejectDeletionWhileTaskIsRunningAndKeepAllData() {
        InMemorySessionRepository sessions = new InMemorySessionRepository();
        InMemoryTaskRepository tasks = new InMemoryTaskRepository();
        AppConfig config = AppConfig.fromEnvironment(Map.of(), Path.of("."));
        SessionService sessionService = new SessionService(sessions, config);
        ChatSession session = sessionService.createSession(RunMode.AGENT);
        TaskSnapshot task = TaskSnapshot.create(session.id(), RunMode.AGENT, "Active task");
        tasks.save(task);

        SessionDeletionService deletionService = new SessionDeletionService(sessions, tasks, ignored -> true);

        assertThrows(IllegalStateException.class, () -> deletionService.deleteSession(session.id()));
        assertTrue(sessions.findById(session.id()).isPresent());
        assertEquals(task, tasks.findById(task.id()).orElseThrow());
    }
}
