package com.bitesharing.util;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class RequestLocationUtil {

    private static final Pattern VOICE_COORDS = Pattern.compile(
            "lat=([-\\d.]+)\\s*,\\s*lng=([-\\d.]+)",
            Pattern.CASE_INSENSITIVE
    );

    private RequestLocationUtil() {
    }

    public static Optional<double[]> parseLatLngFromDeliveryAddress(String deliveryAddress) {
        if (deliveryAddress == null || deliveryAddress.isBlank()) {
            return Optional.empty();
        }
        Matcher matcher = VOICE_COORDS.matcher(deliveryAddress);
        if (!matcher.find()) {
            return Optional.empty();
        }
        try {
            double lat = Double.parseDouble(matcher.group(1));
            double lng = Double.parseDouble(matcher.group(2));
            if (lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180) {
                return Optional.of(new double[]{lat, lng});
            }
        } catch (NumberFormatException ignored) {
            // fall through
        }
        return Optional.empty();
    }

    /** Human-readable snippet from VOICE|text|lat=... delivery strings. */
    public static String extractVoiceRequestText(String deliveryAddress) {
        if (deliveryAddress == null || deliveryAddress.isBlank()) {
            return "";
        }
        String[] parts = deliveryAddress.split("\\|", 3);
        if (parts.length >= 2) {
            return parts[1].trim();
        }
        return deliveryAddress.trim();
    }
}
