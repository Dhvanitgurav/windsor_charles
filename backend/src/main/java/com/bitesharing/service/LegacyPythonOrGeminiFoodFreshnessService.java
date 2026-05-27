package com.bitesharing.service;

import com.bitesharing.dto.FoodFreshnessResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/** Backward-compatible alias for {@code freshness.mode=PYTHON_OR_GEMINI}. */
@Service
@ConditionalOnProperty(value = "freshness.mode", havingValue = "PYTHON_OR_GEMINI")
@RequiredArgsConstructor
@Slf4j
public class LegacyPythonOrGeminiFoodFreshnessService implements FoodFreshnessService {

    private final PythonFoodFreshnessService pythonFoodFreshnessService;
    private final MlVisionFreshnessClient mlVisionFreshnessClient;

    @Override
    public FoodFreshnessResult analyze(byte[] imageBytes, String filename) {
        try {
            return pythonFoodFreshnessService.analyze(imageBytes, filename);
        } catch (Exception e) {
            log.warn("Python CNN freshness unavailable ({}), trying ML vision.", e.getMessage());
            if (!mlVisionFreshnessClient.isConfigured()) {
                throw new RuntimeException(
                        "Python freshness service failed and ML vision is not configured (ml.vision.api.key).", e);
            }
            FoodFreshnessResult ml = mlVisionFreshnessClient.analyze(imageBytes, filename);
            if (ml == null || "UNKNOWN".equalsIgnoreCase(ml.getStatus())) {
                throw new RuntimeException("Python failed and ML vision could not classify the image.", e);
            }
            return ml;
        }
    }
}
