package harness.application.task;

import harness.agent.AgentRunResult;
import harness.agent.budget.TaskBudget;
import harness.agent.budget.TaskBudgetSettings;
import harness.agent.planning.AgentPlan;
import harness.application.approval.ApprovalHandler;
import harness.application.approval.ApprovalRequest;
import harness.application.approval.TaskBudgetApprovalHandler;
import harness.application.event.ApplicationEventPublisher;
import harness.application.event.TaskStateChangedEvent;
import harness.application.session.ChatSession;
import harness.config.RunMode;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Coordinates research, planning, approval and execution as an explicit task state machine. */
public final class TaskManager {

    private final PlanTaskService planTaskService;
    private final AgentTaskServiceFactory agentTaskServiceFactory;
    private final ApprovalHandler approvalHandler;
    private final TaskRepository taskRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final TaskBudgetSettings taskBudgetSettings;
    private final Set<UUID> activeSessions = ConcurrentHashMap.newKeySet();

    public TaskManager(
            PlanTaskService planTaskService,
            AgentTaskServiceFactory agentTaskServiceFactory,
            ApprovalHandler approvalHandler,
            TaskRepository taskRepository
    ) {
        this(planTaskService, agentTaskServiceFactory, approvalHandler, taskRepository,
                ApplicationEventPublisher.noOp(), TaskBudgetSettings.defaults());
    }

    public TaskManager(
            PlanTaskService planTaskService,
            AgentTaskServiceFactory agentTaskServiceFactory,
            ApprovalHandler approvalHandler,
            TaskRepository taskRepository,
            ApplicationEventPublisher eventPublisher
    ) {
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
                agentTaskServiceFactory,
                "Agent task service factory must not be null"
        );
        this.approvalHandler = Objects.requireNonNull(approvalHandler, "Approval handler must not be null");
        this.taskRepository = Objects.requireNonNull(taskRepository, "Task repository must not be null");
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "Event publisher must not be null");
        this.taskBudgetSettings = Objects.requireNonNull(taskBudgetSettings, "Task budget settings must not be null");
    }

    /**
     * Returns the task history associated with a session. This query is exposed at the
     * application layer so frontends can display task history without accessing the repository.
     */
    public List<TaskSnapshot> getTasksForSession(UUID sessionId) {
        Objects.requireNonNull(sessionId, "Session id must not be null");
        return taskRepository.findBySessionId(sessionId);
    }

    /** Executes read-only research and planning for a PLAN session. */
    public TaskSnapshot createPlan(ChatSession session, String userTask) throws IOException {
        validateSessionAndTask(session, userTask, RunMode.PLAN);
        acquireSession(session.id());
        TaskBudget taskBudget = taskBudgetSettings.newBudget();
        try {
            TaskSnapshot task = startTask(session, userTask);
            try {
                taskBudget.checkTimeLimit("task startup");
                task = transition(task, TaskState.RESEARCHING, "Inspecting workspace using read-only tools");
                WorkspaceResearchResult research = planTaskService.researchWorkspace(session, userTask, taskBudget);
                task = save(task.withResearch(research));

                task = transition(task, TaskState.PLANNING, "Creating a plan from workspace findings");
                AgentPlan plan = planTaskService.createPlan(session, userTask, research, taskBudget);
                task = save(task.withPlan(plan));

                taskBudget.checkTimeLimit("plan completion");
                return transition(task, TaskState.COMPLETED, "Read-only plan completed");
            } catch (IOException | RuntimeException exception) {
                markFailed(task, exception);
                throw exception;
            }
        } finally {
            activeSessions.remove(session.id());
        }
    }

    /** Executes research, planning, explicit approval and the AGENT execution loop. */
    public TaskSnapshot executeAgentTask(ChatSession session, String userTask) throws IOException {
        validateSessionAndTask(session, userTask, RunMode.AGENT);
        acquireSession(session.id());
        TaskBudget taskBudget = taskBudgetSettings.newBudget();
        ApprovalHandler taskApprovalHandler = new TaskBudgetApprovalHandler(approvalHandler, taskBudget);
        try {
            TaskSnapshot task = startTask(session, userTask);
            try {
                taskBudget.checkTimeLimit("task startup");
                task = transition(task, TaskState.RESEARCHING, "Inspecting workspace using read-only tools");
                WorkspaceResearchResult research = planTaskService.researchWorkspace(session, userTask, taskBudget);
                task = save(task.withResearch(research));

                task = transition(task, TaskState.PLANNING, "Creating an implementation plan from workspace findings");
                AgentPlan plan = planTaskService.createPlan(session, userTask, research, taskBudget);
                task = save(task.withPlan(plan));

                taskBudget.checkTimeLimit("plan approval");
                task = transition(task, TaskState.WAITING_APPROVAL, "Waiting for user approval of the implementation plan");
                boolean approved = taskApprovalHandler.requestApproval(
                        ApprovalRequest.executePlan(userTask, plan.toPromptText())
                );
                taskBudget.checkTimeLimit("after plan approval");
                task = save(task.withPlanApproval(approved));

                if (!approved) {
                    return transition(task, TaskState.PLAN_REJECTED,
                            "The user rejected the plan; Agent execution was not started");
                }

                task = transition(task, TaskState.RUNNING, "Plan approved; Agent execution started");
                AgentRunResult execution = agentTaskServiceFactory.executeApprovedTask(
                        session, userTask, research, plan, taskBudget, taskApprovalHandler
                );
                taskBudget.checkTimeLimit("task completion");
                if (!execution.completed()) {
                    throw new IOException("Agent execution did not complete within the configured iteration limit");
                }
                task = save(task.withResponse(execution.response()));
                return transition(task, TaskState.COMPLETED, "Agent task completed");
            } catch (IOException | RuntimeException exception) {
                markFailed(task, exception);
                throw exception;
            }
        } finally {
            activeSessions.remove(session.id());
        }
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

    private void acquireSession(UUID sessionId) {
        if (!activeSessions.add(sessionId)) {
            throw new IllegalStateException("A task is already running for this session");
        }
    }

    private TaskSnapshot startTask(ChatSession session, String userTask) {
        TaskSnapshot task = TaskSnapshot.create(session.id(), session.mode(), userTask);
        save(task);
        publish(TaskStateChangedEvent.now(
                session.id(), task.id(), null, TaskState.NEW, "Task created"
        ));
        return task;
    }

    private TaskSnapshot transition(TaskSnapshot task, TaskState nextState, String message) {
        if (!task.state().canTransitionTo(nextState)) {
            throw new IllegalStateException("Invalid task state transition: " + task.state() + " -> " + nextState);
        }
        TaskSnapshot updated = save(task.withState(nextState));
        publish(TaskStateChangedEvent.now(
                updated.sessionId(), updated.id(), task.state(), nextState, message
        ));
        return updated;
    }

    private TaskSnapshot save(TaskSnapshot task) {
        return taskRepository.save(task);
    }

    private void markFailed(TaskSnapshot task, Exception exception) {
        if (task.state().isTerminal()) {
            return;
        }
        String message = exception.getMessage();
        String reason = message == null || message.isBlank()
                ? exception.getClass().getSimpleName()
                : message;
        TaskSnapshot withFailure = save(task.withFailure(reason));
        transition(withFailure, TaskState.FAILED, "Task failed: " + reason);
    }

    private void publish(TaskStateChangedEvent event) {
        try {
            eventPublisher.publish(event);
        } catch (RuntimeException exception) {
            System.getLogger(TaskManager.class.getName()).log(
                    System.Logger.Level.WARNING,
                    "Task state event listener failed",
                    exception
            );
        }
    }
}
