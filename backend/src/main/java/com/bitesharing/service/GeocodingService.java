package com.bitesharing.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
@Slf4j
public class GeocodingService {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<String, double[]> cache = new ConcurrentHashMap<>();

    /**
     * Resolve a human-readable address to [latitude, longitude] using OpenStreetMap Nominatim.
     */
    public double[] geocode(String address) {
        if (address == null || address.isBlank()) {
            return null;
        }
        String key = address.trim().toLowerCase();
        if (cache.containsKey(key)) {
            return cache.get(key);
        }
        try {
            String query = URLEncoder.encode(address.trim() + ", India", StandardCharsets.UTF_8);
            URI uri = URI.create("https://nominatim.openstreetmap.org/search?format=jsonv2&limit=1&q=" + query);
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(10))
                    .header("Accept", "application/json")
                    .header("User-Agent", "ShareBite/1.0")
                    .GET()
                    .build();
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return null;
            }
            JsonNode root = objectMapper.readTree(response.body());
            if (!root.isArray() || root.isEmpty()) {
                return null;
            }
            JsonNode first = root.get(0);
            double lat = first.path("lat").asDouble(Double.NaN);
            double lon = first.path("lon").asDouble(Double.NaN);
            if (!Double.isFinite(lat) || !Double.isFinite(lon)) {
                return null;
            }
            double[] coords = new double[]{lat, lon};
            cache.put(key, coords);
            return coords;
        } catch (Exception e) {
            log.warn("Geocoding failed for address: {}", address, e);
            return null;
        }
    }
}
