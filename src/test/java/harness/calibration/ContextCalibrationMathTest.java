package harness.calibration;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ContextCalibrationMathTest {

    @Test
    void shouldUseWeightedAverageForReportingAndDensestSampleForSafeLimits() {
        ContextCalibrationMath.Result result = ContextCalibrationMath.calculate(
                List.of(
                        new ContextCalibrationMath.Measurement("prose", 10_000, 2_000),
                        new ContextCalibrationMath.Measurement("code", 5_000, 1_500)
                ),
                131_072,
                8_192,
                8_192,
                4_096,
                1.15
        );

        assertEquals(3_500.0 / 15_000.0, result.weightedAverageTokensPerCharacter(), 0.000001);
        assertEquals(0.3, result.maximumObservedTokensPerCharacter(), 0.000001);
        assertEquals("code", result.maximumSampleName());
        assertEquals(0.345, result.recommendedTokensPerCharacter(), 0.000001);
        assertEquals(114_688, result.inputTokenBudget());
        assertEquals((int) Math.floor(114_688 / 0.345), result.maxRequestContextChars());
        assertEquals((int) Math.floor(4_096 / 0.345), result.maxToolResultChars());
    }

    @Test
    void shouldRejectOutputAndSafetyReservesThatExceedContextWindow() {
        assertThrows(IllegalArgumentException.class, () -> ContextCalibrationMath.calculate(
                List.of(new ContextCalibrationMath.Measurement("sample", 1_000, 250)),
                8_192, 4_096, 4_096, 1_024, 1.15));
    }

    @Test
    void shouldRejectEmptyMeasurementSet() {
        assertThrows(IllegalArgumentException.class, () -> ContextCalibrationMath.calculate(
                List.of(), 131_072, 8_192, 8_192, 4_096, 1.15));
    }
}
