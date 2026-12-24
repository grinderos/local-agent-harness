package harness.calibration;

import harness.agent.context.ContextManager;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ContextCalibrationSampleFactoryTest {

    @Test
    void shouldCreateRepresentativeSamplesWithMixedContentAndTools() throws Exception {
        var samples = ContextCalibrationSampleFactory.create("test-model");

        assertEquals(6, samples.size());
        assertTrue(samples.stream().allMatch(sample -> sample.request().model().equals("test-model")));
        assertTrue(samples.stream().anyMatch(sample -> !sample.request().tools().isEmpty()));
        assertTrue(samples.stream().anyMatch(sample -> sample.request().messages().stream()
                .anyMatch(message -> "tool".equals(message.role()))));
        assertTrue(samples.stream().allMatch(sample -> {
            try {
                return ContextManager.serializedSizeInChars(sample.request()) > 1_000;
            } catch (Exception exception) {
                return false;
            }
        }));
    }
}
