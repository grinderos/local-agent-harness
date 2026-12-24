package harness.calibration;

import java.util.List;
import java.util.Objects;

/** Pure calculations for converting measured token density into conservative character limits. */
public final class ContextCalibrationMath {

    private ContextCalibrationMath() {
    }

    public static Result calculate(
            List<Measurement> measurements,
            int contextWindowTokens,
            int maxOutputTokens,
            int safetyMarginTokens,
            int maxToolResultTokens,
            double safetyFactor
    ) {
        Objects.requireNonNull(measurements, "Measurements must not be null");
        if (measurements.isEmpty()) {
            throw new IllegalArgumentException("At least one calibration sample is required");
        }
        if (contextWindowTokens <= 0 || maxOutputTokens <= 0 || safetyMarginTokens <= 0
                || maxToolResultTokens <= 0) {
            throw new IllegalArgumentException("Context and token budgets must be greater than zero");
        }
        if (!Double.isFinite(safetyFactor) || safetyFactor < 1.0 || safetyFactor > 3.0) {
            throw new IllegalArgumentException("Safety factor must be between 1.0 and 3.0");
        }

        long totalChars = 0;
        long totalTokens = 0;
        double maxObservedRatio = 0.0;
        String maximumSampleName = null;
        for (Measurement measurement : measurements) {
            Objects.requireNonNull(measurement, "Measurement must not be null");
            totalChars = Math.addExact(totalChars, measurement.serializedChars());
            totalTokens = Math.addExact(totalTokens, measurement.inputTokens());
            if (measurement.tokensPerCharacter() > maxObservedRatio) {
                maxObservedRatio = measurement.tokensPerCharacter();
                maximumSampleName = measurement.name();
            }
        }
        if (totalChars <= 0 || totalTokens <= 0) {
            throw new IllegalArgumentException("Calibration samples must have positive character and token counts");
        }

        long availableInputTokens = (long) contextWindowTokens - maxOutputTokens - safetyMarginTokens;
        if (availableInputTokens <= 0) {
            throw new IllegalArgumentException("Output reserve and safety margin consume the entire context window");
        }
        int inputTokenBudget = Math.toIntExact(availableInputTokens);

        // Weighted mean: long samples influence the result in proportion to their serialized size.
        double weightedAverageRatio = totalTokens / (double) totalChars;
        // Use the densest observed sample rather than the average as the basis for hard limits.
        double recommendedRatio = maxObservedRatio * safetyFactor;
        int maxRequestChars = floorToPositiveInt(inputTokenBudget / recommendedRatio);
        int maxToolResultChars = floorToPositiveInt(maxToolResultTokens / recommendedRatio);
        if (maxToolResultChars < 128) {
            throw new IllegalArgumentException(
                    "The calculated tool-result character limit is below 128; increase maxToolResultTokens "
                            + "or review the calibration samples");
        }
        maxToolResultChars = Math.min(maxToolResultChars, maxRequestChars);

        return new Result(
                contextWindowTokens,
                maxOutputTokens,
                safetyMarginTokens,
                inputTokenBudget,
                maxToolResultTokens,
                weightedAverageRatio,
                maxObservedRatio,
                maximumSampleName,
                safetyFactor,
                recommendedRatio,
                maxRequestChars,
                maxToolResultChars,
                List.copyOf(measurements)
        );
    }

    private static int floorToPositiveInt(double value) {
        if (!Double.isFinite(value) || value < 1.0) {
            throw new IllegalArgumentException("Calculated character limit is not positive");
        }
        return (int) Math.min(Integer.MAX_VALUE, Math.floor(value));
    }

    public record Measurement(String name, int serializedChars, int inputTokens) {
        public Measurement {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("Sample name must not be empty");
            }
            if (serializedChars <= 0 || inputTokens <= 0) {
                throw new IllegalArgumentException("Sample character and token counts must be positive");
            }
        }

        public double tokensPerCharacter() {
            return inputTokens / (double) serializedChars;
        }
    }

    public record Result(
            int contextWindowTokens,
            int maxOutputTokens,
            int safetyMarginTokens,
            int inputTokenBudget,
            int maxToolResultTokens,
            double weightedAverageTokensPerCharacter,
            double maximumObservedTokensPerCharacter,
            String maximumSampleName,
            double safetyFactor,
            double recommendedTokensPerCharacter,
            int maxRequestContextChars,
            int maxToolResultChars,
            List<Measurement> measurements
    ) {
    }
}
