package harness.application.approval;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApprovalRequestTest {

    @Test
    void shouldCreateDeleteFileRequestWithPathDetails() {
        ApprovalRequest request = ApprovalRequest.deleteFile("src/Example.java");

        assertEquals(ApprovalType.DELETE_FILE, request.type());
        assertEquals("src/Example.java", request.details().get("path"));
        assertEquals("DELETE", request.type().confirmationToken());
    }

    @Test
    void shouldCreateMavenRequestWithCommandContextAndSideEffectWarning() {
        ApprovalRequest request = ApprovalRequest.runMaven(
                "test",
                "mvn -B test",
                Path.of("workspace"),
                Duration.ofSeconds(30)
        );

        assertEquals(ApprovalType.RUN_MAVEN, request.type());
        assertEquals("test", request.details().get("goal"));
        assertEquals("mvn -B test", request.details().get("command"));
        assertEquals("30 seconds", request.details().get("timeout"));
        assertEquals("RUN", request.type().confirmationToken());
        assertTrue(request.details().get("sideEffectsWarning").contains("plugins"));
        assertTrue(request.details().get("sideEffectsWarning").contains("modify files"));
    }

    @Test
    void shouldDefensivelyCopyDetails() {
        java.util.Map<String, String> details = new java.util.LinkedHashMap<>();
        details.put("path", "A.java");
        ApprovalRequest request = new ApprovalRequest(ApprovalType.DELETE_FILE, "Delete file", details);

        details.put("path", "B.java");

        assertEquals("A.java", request.details().get("path"));
        assertThrows(UnsupportedOperationException.class, () -> request.details().put("path", "C.java"));
    }

    @Test
    void shouldRejectInvalidRequest() {
        assertThrows(IllegalArgumentException.class, () -> ApprovalRequest.deleteFile(" "));
        assertThrows(IllegalArgumentException.class, () -> new ApprovalRequest(
                ApprovalType.DELETE_FILE, " ", Map.of()
        ));
        assertThrows(IllegalArgumentException.class, () -> ApprovalRequest.runMaven(
                "test", "mvn test", Path.of("workspace"), Duration.ZERO
        ));
    }
}
