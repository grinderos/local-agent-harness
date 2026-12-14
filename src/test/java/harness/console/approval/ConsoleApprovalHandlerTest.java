package harness.console.approval;

import harness.application.approval.ApprovalRequest;
import harness.application.approval.ApprovalType;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Scanner;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConsoleApprovalHandlerTest {

    @Test
    void shouldApproveOnlyWhenExactTokenIsEntered() {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ConsoleApprovalHandler handler = new ConsoleApprovalHandler(
                new Scanner("DELETE\n"),
                new PrintStream(output, true, StandardCharsets.UTF_8)
        );

        assertTrue(handler.requestApproval(ApprovalRequest.deleteFile("src/Example.java")));
        assertTrue(output.toString(StandardCharsets.UTF_8).contains("src/Example.java"));
        assertTrue(output.toString(StandardCharsets.UTF_8).contains("Type DELETE"));
    }

    @Test
    void shouldRejectWrongToken() {
        ConsoleApprovalHandler handler = new ConsoleApprovalHandler(
                new Scanner("delete\n"),
                new PrintStream(new ByteArrayOutputStream())
        );

        assertFalse(handler.requestApproval(ApprovalRequest.deleteFile("src/Example.java")));
    }

    @Test
    void shouldRejectWhenInputEndsBeforeConfirmation() {
        ConsoleApprovalHandler handler = new ConsoleApprovalHandler(
                new Scanner(""),
                new PrintStream(new ByteArrayOutputStream())
        );

        assertFalse(handler.requestApproval(ApprovalRequest.deleteFile("src/Example.java")));
    }

    @Test
    void shouldUseAnOperationSpecificConfirmationToken() {
        assertTrue(ApprovalType.RUN_MAVEN.confirmationToken().equals("RUN"));
        assertTrue(ApprovalType.EXECUTE_PLAN.confirmationToken().equals("APPROVE"));
    }
}
