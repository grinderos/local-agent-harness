package harness.application.session;

import harness.application.task.TaskSnapshot;
import harness.config.AppConfig;
import harness.config.RunMode;
import harness.model.ChatMessage;
import harness.persistence.session.InMemorySessionRepository;
import harness.persistence.task.InMemoryTaskRepository;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    @Test
    void shouldDeleteAllOtherSessionsAndOrphanTasksButKeepActiveSessionHistory() {
        InMemorySessionRepository sessions = new InMemorySessionRepository();
        InMemoryTaskRepository tasks = new InMemoryTaskRepository();
        AppConfig config = AppConfig.fromEnvironment(Map.of(), Path.of("."));
        SessionService sessionService = new SessionService(sessions, config);

        ChatSession retained = sessionService.createSession(RunMode.AGENT);
        ChatMessage retainedMessage = ChatMessage.assistant("Keep this conversation history");
        sessionService.appendMessage(retained.id(), retainedMessage);
        ChatSession oldAgent = sessionService.createSession(RunMode.AGENT);
        ChatSession oldPlan = sessionService.createSession(RunMode.PLAN);
        TaskSnapshot retainedTask = TaskSnapshot.create(retained.id(), RunMode.AGENT, "Keep this task");
        TaskSnapshot agentTask = TaskSnapshot.create(oldAgent.id(), RunMode.AGENT, "Delete this task");
        TaskSnapshot planTask = TaskSnapshot.create(oldPlan.id(), RunMode.PLAN, "Delete this task too");
        UUID missingSessionId = UUID.randomUUID();
        TaskSnapshot orphanTask = TaskSnapshot.create(missingSessionId, RunMode.AGENT, "Delete orphan record");
        tasks.save(retainedTask);
        tasks.save(agentTask);
        tasks.save(planTask);
        tasks.save(orphanTask);

        SessionDeletionService deletionService = new SessionDeletionService(sessions, tasks, ignored -> false);
        SessionDeletionService.BulkDeletionPreview preview = deletionService.previewDeleteAllExcept(retained.id());

        assertEquals(2, preview.sessionCount());
        assertEquals(3, preview.taskCount());
        assertEquals(1, preview.orphanedTaskCount());

        SessionDeletionService.BulkDeletionResult result = deletionService.deleteAllExcept(retained.id());

        assertEquals(retained.id(), result.retainedSessionId());
        assertEquals(2, result.deletedSessionCount());
        assertEquals(3, result.deletedTaskCount());
        assertEquals(1, result.deletedOrphanedTaskCount());
        assertEquals(1, sessions.findAll().size());
        assertTrue(sessions.findById(retained.id()).isPresent());
        assertEquals(List.of(retainedMessage), sessions.findById(retained.id()).orElseThrow().messages());
        assertEquals(1, tasks.findBySessionId(retained.id()).size());
        assertEquals(retainedTask, tasks.findById(retainedTask.id()).orElseThrow());
        assertTrue(tasks.findBySessionId(oldAgent.id()).isEmpty());
        assertTrue(tasks.findBySessionId(oldPlan.id()).isEmpty());
        assertTrue(tasks.findBySessionId(missingSessionId).isEmpty());
    }

    @Test
    void shouldPreflightAllSessionsAndRejectBulkDeletionWhenAnyOtherTaskIsRunning() {
        InMemorySessionRepository sessions = new InMemorySessionRepository();
        InMemoryTaskRepository tasks = new InMemoryTaskRepository();
        AppConfig config = AppConfig.fromEnvironment(Map.of(), Path.of("."));
        SessionService sessionService = new SessionService(sessions, config);

        ChatSession retained = sessionService.createSession(RunMode.PLAN);
        ChatSession firstTarget = sessionService.createSession(RunMode.PLAN);
        ChatSession runningTarget = sessionService.createSession(RunMode.AGENT);
        tasks.save(TaskSnapshot.create(retained.id(), RunMode.PLAN, "Retained task"));
        tasks.save(TaskSnapshot.create(firstTarget.id(), RunMode.PLAN, "First old task"));
        tasks.save(TaskSnapshot.create(runningTarget.id(), RunMode.AGENT, "Running task"));

        SessionDeletionService deletionService = new SessionDeletionService(
                sessions, tasks, sessionId -> sessionId.equals(runningTarget.id()));

        assertThrows(IllegalStateException.class, () -> deletionService.deleteAllExcept(retained.id()));
        assertEquals(3, sessions.findAll().size());
        assertEquals(3, tasks.findAll().size());
        assertTrue(sessions.findById(firstTarget.id()).isPresent());
        assertTrue(sessions.findById(runningTarget.id()).isPresent());
    }
}
