package com.bitesharing.service;

import com.bitesharing.dto.FoodFreshnessResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ShareBite ML vision engine for food-freshness screening (server-side only).
 * Used by {@code freshness.mode=ML_VISION} (and legacy {@code GEMINI} alias), hybrid, and fallback chains.
 */
@Service
@Slf4j
public class MlVisionFreshnessClient {

    private static final Pattern JSON_OBJECT = Pattern.compile("\\{[^{}]*(?:\\{[^{}]*}[^{}]*)*}");

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String model;
    private final double temperature;
    private final boolean useJsonMimeType;
    private final String publicModelLabel;

    public MlVisionFreshnessClient(
            @Qualifier("freshnessRestTemplate") RestTemplate restTemplate,
            ObjectMapper objectMapper,
            @Value("${ml.vision.api.key:${gemini.api.key:}}") String apiKey,
            @Value("${ml.vision.model:${gemini.model:gemini-1.5-pro}}") String model,
            @Value("${ml.vision.temperature:${gemini.temperature:0.12}}") double temperature,
            @Value("${ml.vision.use-json-mode:${gemini.freshness.use-json-mode:true}}") boolean useJsonMimeType,
            @Value("${freshness.client-model-label:food-freshness-v1}") String publicModelLabel) {
        this.restTemplate = restTemplate;
        this.objectMapper = objectMapper;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model == null || model.isBlank() ? "gemini-1.5-pro" : model.trim();
        this.temperature = temperature;
        this.useJsonMimeType = useJsonMimeType;
        this.publicModelLabel = publicModelLabel == null || publicModelLabel.isBlank()
                ? "food-freshness-v1" : publicModelLabel.trim();
    }

    public boolean isConfigured() {
        return !apiKey.isEmpty();
    }

    public FoodFreshnessResult analyze(byte[] imageBytes, String filename) {
        long start = System.currentTimeMillis();
        if (!isConfigured()) {
            return unknown(start, "ML vision API key not configured.");
        }
        try {
            String mime = inferImageMimeType(filename, imageBytes);
            String imageData = Base64.getEncoder().encodeToString(imageBytes);
            return callVisionStructured(imageData, mime, start);
        } catch (RestClientException e) {
            log.warn("ML vision request failed: {}", e.getMessage());
            return unknown(start, "ML vision service unavailable.");
        } catch (Exception e) {
            log.warn("ML vision processing error: {}", e.getMessage(), e);
            return unknown(start, "ML vision processing failed.");
        }
    }

    private FoodFreshnessResult callVisionStructured(String imageData, String mime, long start) throws Exception {
        String url = endpointUrl();
        String raw;
        try {
            raw = postGenerateContent(url, buildRequestBody(imageData, mime, useJsonMimeType));
        } catch (HttpStatusCodeException e) {
            if (useJsonMimeType && e.getStatusCode().value() == 400) {
                log.warn("ML vision rejected JSON schema mode ({}); retrying without responseSchema.", e.getMessage());
                raw = postGenerateContent(url, buildRequestBody(imageData, mime, false));
            } else {
                throw e;
            }
        }
        if (raw == null) {
            return unknown(start, "Empty response from ML vision service.");
        }
        JsonNode root = objectMapper.readTree(raw);
        if (root.has("promptFeedback")) {
            JsonNode pf = root.get("promptFeedback");
            if (pf != null && pf.has("blockReason")) {
                log.warn("ML vision blocked prompt: {}", pf.get("blockReason"));
                return unknown(start, "Content blocked by safety filters.");
            }
        }
        String text = extractModelText(root);
        if (text == null || text.isBlank()) {
            log.warn("ML vision empty text; body snippet: {}", raw.length() > 400 ? raw.substring(0, 400) : raw);
            return unknown(start, "ML vision returned no output.");
        }
        ParsedJson parsed = parseFreshnessJson(text);
        if (parsed == null && useJsonMimeType) {
            String raw2 = postGenerateContent(url, buildRequestBody(imageData, mime, false));
            if (raw2 != null) {
                String text2 = extractModelText(objectMapper.readTree(raw2));
                parsed = text2 != null ? parseFreshnessJson(text2) : null;
            }
        }
        if (parsed == null) {
            log.warn("Could not parse ML vision JSON from: {}", text.length() > 200 ? text.substring(0, 200) : text);
            return unknown(start, "Could not parse ML vision output.");
        }

        String status = parsed.status();
        double confidence = clamp01(parsed.confidence());
        String message = toPublicMessage(status, confidence);

        Map<String, Double> probs = new HashMap<>();
        if ("FRESH".equals(status)) {
            probs.put("fresh", confidence);
            probs.put("rotten", Math.max(0.0, 1.0 - confidence));
        } else {
            probs.put("rotten", confidence);
            probs.put("fresh", Math.max(0.0, 1.0 - confidence));
        }
        int predIdx = "FRESH".equals(status) ? 0 : 1;
        Integer expiry;
        if ("ROTTEN".equals(status)) {
            expiry = 0;
        } else if (confidence < 0.58) {
            expiry = 0;
        } else {
            expiry = 4;
        }

        return FoodFreshnessResult.builder()
                .status(status)
                .confidence(confidence)
                .modelUsed(publicModelLabel)
                .processingTimeMs(System.currentTimeMillis() - start)
                .message(message)
                .estimatedExpiryHours(expiry)
                .classProbabilities(probs)
                .predictedClassIndex(predIdx)
                .build();
    }

    private static String toPublicMessage(String status, double confidence) {
        if ("ROTTEN".equals(status)) {
            return "Did not pass ML freshness screening — consider compost routing.";
        }
        if (confidence < 0.58) {
            return "Low-confidence ML result — manual review recommended.";
        }
        return "Passed ML freshness screening.";
    }

    private String postGenerateContent(String url, Map<String, Object> body) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<String> request = new HttpEntity<>(objectMapper.writeValueAsString(body), headers);
        ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.POST, request, String.class);
        if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
            log.warn("ML vision HTTP {}", response.getStatusCode());
            return null;
        }
        return response.getBody();
    }

    private Map<String, Object> buildRequestBody(String imageData, String mime, boolean jsonMode) {
        Map<String, Object> systemInstruction = Map.of(
                "parts",
                List.of(Map.of("text", buildSystemPrompt()))
        );
        Map<String, Object> userPartText = Map.of("text", buildUserPrompt(jsonMode));
        Map<String, Object> userPartImage = Map.of(
                "inlineData",
                Map.of("mimeType", mime, "data", imageData)
        );
        Map<String, Object> contents = Map.of(
                "parts",
                List.of(userPartText, userPartImage)
        );

        Map<String, Object> generationConfig = new LinkedHashMap<>();
        generationConfig.put("temperature", temperature);
        generationConfig.put("topP", 0.9);
        if (jsonMode) {
            generationConfig.put("responseMimeType", "application/json");
            generationConfig.put("responseSchema", buildFreshnessResponseSchema());
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("systemInstruction", systemInstruction);
        body.put("contents", List.of(contents));
        body.put("generationConfig", generationConfig);
        return body;
    }

    private Map<String, Object> buildFreshnessResponseSchema() {
        Map<String, Object> statusProp = new LinkedHashMap<>();
        statusProp.put("type", "STRING");
        statusProp.put("enum", List.of("FRESH", "ROTTEN"));

        Map<String, Object> confidenceProp = Map.of("type", "NUMBER");

        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("status", statusProp);
        properties.put("confidence", confidenceProp);

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "OBJECT");
        schema.put("properties", properties);
        schema.put("required", List.of("status", "confidence"));
        return schema;
    }

    private String buildSystemPrompt() {
        return """
                You are a food-safety ML classifier for surplus meal donations.
                Output only FRESH or ROTTEN based on visible spoilage cues (mold, decay, pests, slime).
                Do NOT name, list, or describe specific foods, dishes, or ingredients.
                Do NOT include free-text explanations — only structured status and confidence.""";
    }

    private String buildUserPrompt(boolean schemaBacked) {
        if (schemaBacked) {
            return "Run ML freshness classification. JSON only per schema (status, confidence). No food names.";
        }
        return """
                Classify freshness for donation routing. Output exactly one JSON object:
                "status" (FRESH or ROTTEN), "confidence" (0 to 1).
                No markdown, no food descriptions, no extra keys.""";
    }

    private String endpointUrl() {
        String m = model.startsWith("models/") ? model.substring("models/".length()) : model;
        return String.format(
                "https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent?key=%s",
                m,
                apiKey);
    }

    private static String inferImageMimeType(String filename, byte[] bytes) {
        if (bytes != null && bytes.length >= 8) {
            if (bytes[0] == (byte) 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') {
                return "image/png";
            }
            if (bytes[0] == (byte) 0xff && bytes[1] == (byte) 0xd8 && bytes[2] == (byte) 0xff) {
                return "image/jpeg";
            }
            if (bytes.length >= 12 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[8] == 'W'
                    && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
                return "image/webp";
            }
        }
        String name = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        if (name.endsWith(".png")) {
            return "image/png";
        }
        if (name.endsWith(".webp")) {
            return "image/webp";
        }
        if (name.endsWith(".gif")) {
            return "image/gif";
        }
        return "image/jpeg";
    }

    private String extractModelText(JsonNode root) {
        if (root == null || !root.has("candidates") || !root.get("candidates").isArray()) {
            return null;
        }
        JsonNode candidates = root.get("candidates");
        if (candidates.isEmpty()) {
            return null;
        }
        JsonNode candidate = candidates.get(0);
        if (candidate != null && candidate.has("finishReason")) {
            String fr = candidate.get("finishReason").asText("");
            if ("SAFETY".equalsIgnoreCase(fr) || "BLOCKLIST".equalsIgnoreCase(fr)) {
                log.warn("ML vision finishReason={}", fr);
                return null;
            }
        }
        if (candidate == null || !candidate.has("content")) {
            return null;
        }
        JsonNode content = candidate.get("content");
        if (!content.has("parts") || !content.get("parts").isArray()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (JsonNode part : content.get("parts")) {
            if (part.has("text")) {
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(part.get("text").asText());
            }
        }
        return sb.length() == 0 ? null : sb.toString().trim();
    }

    private ParsedJson parseFreshnessJson(String raw) {
        String s = stripCodeFence(raw).trim();
        try {
            JsonNode node = objectMapper.readTree(s);
            if (node.has("status") && node.has("confidence")) {
                String status = node.get("status").asText("").trim().toUpperCase(Locale.ROOT);
                if (!"FRESH".equals(status) && !"ROTTEN".equals(status)) {
                    return null;
                }
                double conf = node.get("confidence").asDouble(Double.NaN);
                if (Double.isNaN(conf)) {
                    return null;
                }
                return new ParsedJson(status, conf);
            }
        } catch (Exception ignored) {
            // try regex extract
        }
        Matcher m = JSON_OBJECT.matcher(s);
        if (m.find()) {
            try {
                JsonNode node = objectMapper.readTree(m.group());
                if (node.has("status") && node.has("confidence")) {
                    String status = node.get("status").asText("").trim().toUpperCase(Locale.ROOT);
                    if (!"FRESH".equals(status) && !"ROTTEN".equals(status)) {
                        return null;
                    }
                    double conf = node.get("confidence").asDouble(Double.NaN);
                    return new ParsedJson(status, conf);
                }
            } catch (Exception ignored2) {
                return null;
            }
        }
        return null;
    }

    private static String stripCodeFence(String text) {
        String t = text.trim();
        if (t.startsWith("```")) {
            int nl = t.indexOf('\n');
            if (nl > 0) {
                t = t.substring(nl + 1);
            }
            int end = t.lastIndexOf("```");
            if (end > 0) {
                t = t.substring(0, end).trim();
            }
        }
        return t;
    }

    private static double clamp01(double v) {
        if (Double.isNaN(v) || v < 0) {
            return 0.0;
        }
        return Math.min(1.0, v);
    }

    private FoodFreshnessResult unknown(long start, String message) {
        return FoodFreshnessResult.builder()
                .status("UNKNOWN")
                .confidence(0.0)
                .modelUsed(publicModelLabel)
                .processingTimeMs(System.currentTimeMillis() - start)
                .message(message)
                .estimatedExpiryHours(0)
                .classProbabilities(Map.of())
                .predictedClassIndex(null)
                .build();
    }

    private record ParsedJson(String status, double confidence) {
    }

    public FoodFreshnessResult analyzeForHybrid(byte[] imageBytes, String filename) {
        return analyze(imageBytes, filename);
    }
}
