package com.bitesharing.service;

import com.bitesharing.dto.FoodFreshnessResult;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * ML vision-only freshness screening. Enable with {@code freshness.mode=ML_VISION} (or legacy {@code GEMINI}).
 */
@Service
@ConditionalOnProperty(value = "freshness.mode", havingValue = "ML_VISION")
@RequiredArgsConstructor
public class MlVisionFoodFreshnessService implements FoodFreshnessService {

    private final MlVisionFreshnessClient mlVisionFreshnessClient;

    @Override
    public FoodFreshnessResult analyze(byte[] imageBytes, String filename) {
        return mlVisionFreshnessClient.analyze(imageBytes, filename);
    }
}
