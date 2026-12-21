package harness.application.approval;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScopeExtensionApprovalRequestTest {

    @Test
    void shouldDescribeTheRequestedPathsReasonAndScopeLimit() {
        ApprovalRequest request = ApprovalRequest.extendFileScope(
                List.of("src/main/java/demo/Service.java", "src/test/java/demo/ServiceTest.java"),
                "The change requires updating the service and its focused test.",
                3,
                32
        );

        assertEquals(ApprovalType.EXTEND_FILE_SCOPE, request.type());
        assertEquals("ALLOW", request.type().confirmationToken());
        assertTrue(request.details().get("paths").contains("Service.java"));
        assertTrue(request.details().get("reason").contains("focused test"));
        assertEquals("3", request.details().get("currentFileCount"));
        assertEquals("2", request.details().get("additionalFileCount"));
        assertEquals("32", request.details().get("maximumFileCount"));
    }

    @Test
    void shouldRejectAnExtensionThatWouldExceedTheFileLimit() {
        assertThrows(IllegalArgumentException.class, () -> ApprovalRequest.extendFileScope(
                List.of("one.txt"), "Need another file.", 32, 32));
    }
}
