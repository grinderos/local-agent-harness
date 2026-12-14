package harness.console.approval;

import harness.application.approval.ApprovalHandler;
import harness.application.approval.ApprovalRequest;

import java.io.PrintStream;
import java.util.Objects;
import java.util.Scanner;

/** Console adapter for the application-level approval port. */
public final class ConsoleApprovalHandler implements ApprovalHandler {

    private final Scanner scanner;
    private final PrintStream output;

    public ConsoleApprovalHandler(Scanner scanner, PrintStream output) {
        this.scanner = Objects.requireNonNull(scanner, "Scanner must not be null");
        this.output = Objects.requireNonNull(output, "Output stream must not be null");
    }

    @Override
    public boolean requestApproval(ApprovalRequest request) {
        Objects.requireNonNull(request, "Approval request must not be null");

        output.println();
        output.println("========================================");
        output.println("APPROVAL REQUIRED: " + request.type());
        output.println(request.summary());
        request.details().forEach((key, value) -> output.println(key + ": " + value));
        output.println("========================================");
        output.print("Type " + request.type().confirmationToken() + " to approve; anything else cancels: ");
        output.flush();

        if (!scanner.hasNextLine()) {
            output.println("No confirmation received. Operation cancelled.");
            return false;
        }

        String confirmation = scanner.nextLine().trim();
        boolean approved = request.type().confirmationToken().equals(confirmation);
        if (!approved) {
            output.println("Operation cancelled by user.");
        }
        return approved;
    }
}
