package harness.console.approval;

import harness.application.approval.ApprovalHandler;
import harness.application.approval.ApprovalRequest;
import harness.cancellation.CancellationToken;
import harness.console.ConsoleInput;

import java.io.PrintStream;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Scanner;

/** Console adapter for the application-level approval port. */
public final class ConsoleApprovalHandler implements ApprovalHandler {

    public static final Duration DEFAULT_APPROVAL_TIMEOUT = Duration.ofMinutes(10);

    private final ConsoleInput input;
    private final PrintStream output;
    private final Duration approvalTimeout;

    public ConsoleApprovalHandler(ConsoleInput input, PrintStream output) {
        this(input, output, DEFAULT_APPROVAL_TIMEOUT);
    }

    /** Constructor with an injectable timeout for deterministic tests and embedded hosts. */
    public ConsoleApprovalHandler(ConsoleInput input, PrintStream output, Duration approvalTimeout) {
        this.input = Objects.requireNonNull(input, "Console input must not be null");
        this.output = Objects.requireNonNull(output, "Output stream must not be null");
        this.approvalTimeout = Objects.requireNonNull(approvalTimeout, "Approval timeout must not be null");
        if (approvalTimeout.isZero() || approvalTimeout.isNegative()) {
            throw new IllegalArgumentException("Approval timeout must be greater than zero");
        }
    }

    /** Compatibility constructor; the Scanner is shared through the single ConsoleInput owner. */
    @SuppressWarnings("removal")
    @Deprecated(forRemoval = true)
    public ConsoleApprovalHandler(Scanner scanner, PrintStream output) {
        this(ConsoleInput.shared(scanner), output);
    }

    @Override
    public boolean requestApproval(ApprovalRequest request) {
        return requestApproval(request, CancellationToken.none());
    }

    @Override
    public boolean requestApproval(ApprovalRequest request, CancellationToken cancellationToken) {
        Objects.requireNonNull(request, "Approval request must not be null");
        Objects.requireNonNull(cancellationToken, "Cancellation token must not be null");

        output.println();
        output.println("========================================");
        output.println("[" + LocalDateTime.now() + "] " + "APPROVAL REQUIRED: " + request.type());
        output.println(request.summary());
        request.details().forEach((key, value) -> output.println(key + ": " + value));
        output.println("========================================");
        output.print("[" + LocalDateTime.now() +"] " + "Type " + request.type().confirmationToken() + " to approve; anything else cancels: ");
        output.flush();

        final ConsoleInput.ReadResult result;
        try {
            result = input.readApprovalLine(approvalTimeout, cancellationToken);
        } catch (java.io.IOException exception) {
            output.println("Could not read approval input: " + safeMessage(exception));
            return false;
        }

        if (result.status() == ConsoleInput.ReadStatus.TIMED_OUT) {
            output.println("Approval timed out after " + describeTimeout(approvalTimeout) + ". Operation cancelled.");
            return false;
        }
        if (result.status() == ConsoleInput.ReadStatus.END_OF_INPUT) {
            output.println("No confirmation received. Operation cancelled.");
            return false;
        }

        String confirmation = result.line().trim();
        boolean approved = request.type().confirmationToken().equals(confirmation);
        if (!approved) {
            output.println("Operation cancelled by user.");
        }
        return approved;
    }

    private static String describeTimeout(Duration timeout) {
        long seconds = timeout.toSeconds();
        if (seconds >= 60 && seconds % 60 == 0) {
            long minutes = seconds / 60;
            return minutes + (minutes == 1 ? " minute" : " minutes");
        }
        if (seconds > 0) {
            return seconds + (seconds == 1 ? " second" : " seconds");
        }
        return timeout.toMillis() + " milliseconds";
    }

    private static String safeMessage(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }
}
