package harness.application.task;

import harness.agent.AgentRunResult;
import harness.agent.budget.TaskBudget;
import harness.agent.budget.TaskBudgetSettings;
import harness.agent.event.AgentExecutionListener;
import harness.agent.planning.AgentPlan;
import harness.application.approval.ApprovalHandler;
import harness.application.approval.ApprovalRequest;
import harness.application.approval.TaskBudgetApprovalHandler;
import harness.application.event.ApplicationEventPublisher;
import harness.application.event.TaskStateChangedEvent;
import harness.application.session.ChatSession;
import harness.cancellation.CancellationToken;
import harness.cancellation.TaskCancelledException;
import harness.config.RunMode;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Coordinates research, planning, approval, execution and cancellation of application tasks. */
public final class TaskManager {

    private final PlanTaskService planTaskService;
    private final AgentTaskServiceFactory agentTaskServiceFactory;
    private final ApprovalHandler approvalHandler;
    private final TaskRepository taskRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final TaskBudgetSettings taskBudgetSettings;
    private final ConcurrentMap<UUID, ActiveTask> activeTasks = new ConcurrentHashMap<>();

    public TaskManager(PlanTaskService planTaskService, AgentTaskServiceFactory agentTaskServiceFactory,
                       ApprovalHandler approvalHandler, TaskRepository taskRepository) {
        this(planTaskService, agentTaskServiceFactory, approvalHandler, taskRepository,
                ApplicationEventPublisher.noOp(), TaskBudgetSettings.defaults());
    }

    public TaskManager(PlanTaskService planTaskService, AgentTaskServiceFactory agentTaskServiceFactory,
                       ApprovalHandler approvalHandler, TaskRepository taskRepository,
                       ApplicationEventPublisher eventPublisher) {
        this(planTaskService, agentTaskServiceFactory, approvalHandler, taskRepository,
                eventPublisher, TaskBudgetSettings.defaults());
    }

    public TaskManager(
            PlanTaskService planTaskService,
            AgentTaskServiceFactory agentTaskServiceFactory,
            ApprovalHandler approvalHandler,
            TaskRepository taskRepository,
            ApplicationEventPublisher eventPublisher,
            TaskBudgetSettings taskBudgetSettings
    ) {
        this.planTaskService = Objects.requireNonNull(planTaskService, "Plan task service must not be null");
        this.agentTaskServiceFactory = Objects.requireNonNull(
                agentTaskServiceFactory, "Agent task service factory must not be null");
        this.approvalHandler = Objects.requireNonNull(approvalHandler, "Approval handler must not be null");
        this.taskRepository = Objects.requireNonNull(taskRepository, "Task repository must not be null");
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "Event publisher must not be null");
        this.taskBudgetSettings = Objects.requireNonNull(taskBudgetSettings, "Task budget settings must not be null");
    }

    public List<TaskSnapshot> getTasksForSession(UUID sessionId) {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        return taskRepository.findBySessionId(sessionId);
    }

    /** Requests cancellation for the active PLAN/AGENT task attached to a session. */
    public boolean cancelTask(UUID sessionId) {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        ActiveTask activeTask = activeTasks.get(sessionId);
        if (activeTask == null) {
            return false;
        }
        synchronized (activeTask) {
            if (activeTask.finished) {
                return false;
            }
            return activeTask.cancellationToken.cancel("Task cancellation requested by user");
        }
    }

    public boolean isTaskRunning(UUID sessionId) {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        ActiveTask activeTask = activeTasks.get(sessionId);
        if (activeTask == null) {
            return false;
        }
        synchronized (activeTask) {
            return !activeTask.finished;
        }
    }

    /** Executes read-only research and planning for a PLAN session. */
    public TaskSnapshot createPlan(ChatSession session, String userTask) throws IOException {
        validateSessionAndTask(session, userTask, RunMode.PLAN);
        ActiveTask activeTask = acquireTask(session.id());
        TaskBudget taskBudget = taskBudgetSettings.newBudget(activeTask.cancellationToken);
        try {
            TaskSnapshot task = startTask(session, userTask, activeTask);
            try {
                taskBudget.checkTimeLimit("task startup");
                task = transition(task, TaskState.RESEARCHING, "Inspecting workspace using read-only tools");
                WorkspaceResearchResult research = planTaskService.researchWorkspace(
                        session, userTask, taskBudget,
                        activeTask.listenerFor(TaskExecutionReport.Phase.WORKSPACE_RESEARCH));
                task = save(task.withResearch(research));

                task = transition(task, TaskState.PLANNING, "Creating a plan from workspace findings");
                AgentPlan plan = planTaskService.createPlan(session, userTask, research, taskBudget);
                task = save(task.withPlan(plan));
                taskBudget.checkTimeLimit("plan completion");
                return finishTask(activeTask, task, TaskState.COMPLETED, "Read-only plan completed");
            } catch (TaskCancelledException exception) {
                return markCancelled(activeTask, task, exception);
            } catch (IOException | RuntimeException exception) {
                TaskSnapshot terminal = markFailedOrCancelled(activeTask, task, exception);
                if (terminal.state() == TaskState.CANCELLED) {
                    return terminal;
                }
                throw exception;
            }
        } finally {
            activeTasks.remove(session.id(), activeTask);
        }
    }

    /** Executes research, planning, explicit approval and the AGENT execution loop. */
    public TaskSnapshot executeAgentTask(ChatSession session, String userTask) throws IOException {
        validateSessionAndTask(session, userTask, RunMode.AGENT);
        ActiveTask activeTask = acquireTask(session.id());
        TaskBudget taskBudget = taskBudgetSettings.newBudget(activeTask.cancellationToken);
        ApprovalHandler taskApprovalHandler = new TaskBudgetApprovalHandler(approvalHandler, taskBudget);
        try {
            TaskSnapshot task = startTask(session, userTask, activeTask);
            try {
                taskBudget.checkTimeLimit("task startup");
                task = transition(task, TaskState.RESEARCHING, "Inspecting workspace using read-only tools");
                WorkspaceResearchResult research = planTaskService.researchWorkspace(
                        session, userTask, taskBudget,
                        activeTask.listenerFor(TaskExecutionReport.Phase.WORKSPACE_RESEARCH));
                task = save(task.withResearch(research));

                task = transition(task, TaskState.PLANNING, "Creating an implementation plan from workspace findings");
                AgentPlan plan = planTaskService.createPlan(session, userTask, research, taskBudget);
                task = save(task.withPlan(plan));

                taskBudget.checkTimeLimit("plan approval");
                task = transition(task, TaskState.WAITING_APPROVAL,
                        "Waiting for user approval of the implementation plan");
                boolean approved = taskApprovalHandler.requestApproval(
                        ApprovalRequest.executePlan(userTask, plan.toPromptText()));
                taskBudget.checkTimeLimit("after plan approval");
                task = save(task.withPlanApproval(approved));

                if (!approved) {
                    return finishTask(activeTask, task, TaskState.PLAN_REJECTED,
                            "The user rejected the plan; Agent execution was not started");
                }

                task = transition(task, TaskState.RUNNING, "Plan approved; Agent execution started");
                AgentRunResult execution = agentTaskServiceFactory.executeApprovedTask(
                        session, userTask, research, plan, taskBudget, taskApprovalHandler,
                        activeTask.listenerFor(TaskExecutionReport.Phase.AGENT_EXECUTION));
                taskBudget.checkTimeLimit("task completion");
                if (!execution.completed()) {
                    throw new IOException("Agent execution did not complete within the configured iteration limit");
                }
                task = save(task.withResponse(execution.response()));
                return finishTask(activeTask, task, TaskState.COMPLETED, "Agent task completed");
            } catch (TaskCancelledException exception) {
                return markCancelled(activeTask, task, exception);
            } catch (IOException | RuntimeException exception) {
                TaskSnapshot terminal = markFailedOrCancelled(activeTask, task, exception);
                if (terminal.state() == TaskState.CANCELLED) {
                    return terminal;
                }
                throw exception;
            }
        } finally {
            activeTasks.remove(session.id(), activeTask);
        }
    }

    private ActiveTask acquireTask(UUID sessionId) {
        ActiveTask activeTask = new ActiveTask(new CancellationToken());
        if (activeTasks.putIfAbsent(sessionId, activeTask) != null) {
            throw new IllegalStateException("A task is already running for this session");
        }
        return activeTask;
    }

    private void validateSessionAndTask(ChatSession session, String userTask, RunMode requiredMode) {
        Objects.requireNonNull(session, "Session must not be null");
        if (session.mode() != requiredMode) {
            throw new IllegalArgumentException("TaskManager requires a " + requiredMode + " session");
        }
        if (userTask == null || userTask.isBlank()) {
            throw new IllegalArgumentException("User task must not be empty");
        }
    }

    private TaskSnapshot startTask(ChatSession session, String userTask, ActiveTask activeTask) {
        TaskSnapshot task = TaskSnapshot.create(session.id(), session.mode(), userTask);
        activeTask.startRecorder(task.createdAt());
        save(task);
        publish(TaskStateChangedEvent.now(session.id(), task.id(), null, TaskState.NEW, "Task created"));
        return task;
    }

    private TaskSnapshot finishTask(ActiveTask activeTask, TaskSnapshot task, TaskState terminalState, String message) {
        synchronized (activeTask) {
            if (activeTask.cancellationToken.isCancellationRequested() && terminalState != TaskState.CANCELLED) {
                return markCancelledLocked(activeTask, task,
                        new TaskCancelledException(activeTask.cancellationToken.cancellationReason()));
            }
            TaskExecutionReport report = activeTask.recorder.finish(terminalState, null);
            TaskSnapshot withReport = save(task.withExecutionReport(report));
            TaskSnapshot terminal = transition(withReport, terminalState, message);
            activeTask.finished = true;
            return terminal;
        }
    }

    private TaskSnapshot markCancelled(ActiveTask activeTask, TaskSnapshot task, TaskCancelledException exception) {
        synchronized (activeTask) {
            return markCancelledLocked(activeTask, task, exception);
        }
    }

    private TaskSnapshot markCancelledLocked(
            ActiveTask activeTask, TaskSnapshot task, TaskCancelledException exception) {
        if (task.state().isTerminal()) {
            activeTask.finished = true;
            return task;
        }
        TaskExecutionReport report = activeTask.recorder.finish(TaskState.CANCELLED, safeMessage(exception));
        TaskSnapshot withReport = save(task.withExecutionReport(report));
        TaskSnapshot cancelled = transition(withReport, TaskState.CANCELLED,
                "Task cancelled: " + safeMessage(exception));
        activeTask.finished = true;
        return cancelled;
    }

    private TaskSnapshot transition(TaskSnapshot task, TaskState nextState, String message) {
        if (!task.state().canTransitionTo(nextState)) {
            throw new IllegalStateException("Invalid task state transition: " + task.state() + " -> " + nextState);
        }
        TaskSnapshot updated = save(task.withState(nextState));
        publish(TaskStateChangedEvent.now(updated.sessionId(), updated.id(), task.state(), nextState, message));
        return updated;
    }

    private TaskSnapshot save(TaskSnapshot task) {
        return taskRepository.save(task);
    }

    private TaskSnapshot markFailedOrCancelled(ActiveTask activeTask, TaskSnapshot task, Exception exception) {
        synchronized (activeTask) {
            if (task.state().isTerminal()) {
                activeTask.finished = true;
                return task;
            }
            if (activeTask.cancellationToken.isCancellationRequested()) {
                return markCancelledLocked(activeTask, task,
                        new TaskCancelledException(activeTask.cancellationToken.cancellationReason()));
            }
            String reason = safeMessage(exception);
            TaskExecutionReport report = activeTask.recorder.finish(TaskState.FAILED, reason);
            TaskSnapshot withFailureAndReport = save(task.withFailure(reason).withExecutionReport(report));
            TaskSnapshot failed = transition(withFailureAndReport, TaskState.FAILED, "Task failed: " + reason);
            activeTask.finished = true;
            return failed;
        }
    }

    private String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }

    private void publish(TaskStateChangedEvent event) {
        try {
            eventPublisher.publish(event);
        } catch (RuntimeException exception) {
            System.getLogger(TaskManager.class.getName()).log(
                    System.Logger.Level.WARNING, "Task state event listener failed", exception);
        }
    }

    private static final class ActiveTask {
        private final CancellationToken cancellationToken;
        private boolean finished;
        private TaskExecutionRecorder recorder;

        private ActiveTask(CancellationToken cancellationToken) {
            this.cancellationToken = cancellationToken;
        }

        private void startRecorder(java.time.Instant startedAt) {
            if (recorder != null) {
                throw new IllegalStateException("Task execution recorder has already been initialized");
            }
            recorder = new TaskExecutionRecorder(startedAt);
        }

        private AgentExecutionListener listenerFor(TaskExecutionReport.Phase phase) {
            if (recorder == null) {
                throw new IllegalStateException("Task execution recorder has not been initialized");
            }
            return event -> recorder.accept(phase, event);
        }
    }
}
