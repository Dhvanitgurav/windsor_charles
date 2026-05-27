package com.bitesharing.service;

import com.bitesharing.dto.FoodFreshnessResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(value = "freshness.mode", havingValue = "ML_VISION_OR_PYTHON")
@RequiredArgsConstructor
@Slf4j
public class MlVisionOrPythonFoodFreshnessService implements FoodFreshnessService {

    private final PythonFoodFreshnessService pythonFoodFreshnessService;
    private final MlVisionFreshnessClient mlVisionFreshnessClient;

    @Override
    public FoodFreshnessResult analyze(byte[] imageBytes, String filename) {
        if (mlVisionFreshnessClient.isConfigured()) {
            try {
                FoodFreshnessResult ml = mlVisionFreshnessClient.analyze(imageBytes, filename);
                if (ml != null && !"UNKNOWN".equalsIgnoreCase(ml.getStatus())) {
                    return ml;
                }
                log.warn("ML vision returned UNKNOWN; falling back to Python CNN.");
            } catch (Exception e) {
                log.warn("ML vision failed ({}); falling back to Python CNN.", e.getMessage());
            }
        } else {
            log.debug("ML vision not configured; using Python CNN only.");
        }
        try {
            return pythonFoodFreshnessService.analyze(imageBytes, filename);
        } catch (Exception e) {
            throw new RuntimeException("Freshness failed: ML vision inconclusive and Python CNN failed.", e);
        }
    }
}
