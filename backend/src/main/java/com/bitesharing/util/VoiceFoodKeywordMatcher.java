package com.bitesharing.util;

import java.util.List;
import java.util.Locale;

/**
 * Simple keyword-based food/hunger intent detection for voice requests (not AI/chatbot).
 */
public final class VoiceFoodKeywordMatcher {

    private static final List<String> KEYWORDS = List.of(
            // English
            "food", "hungry", "hunger", "starving", "meal", "meals", "eat", "need food", "need food help",
            "food help", "need meal", "i need food", "i need food help", "i am hungry", "want food",
            // Hindi Devanagari
            "खाना", "भूख", "भूखा", "भूखी", "भोजन", "रोटी", "खाना चाहिए", "मुझे खाना",
            "मुझे खाना चाहिए", "भूख लगी", "भूख लग रही", "मदद चाहिए", "अन्न", "भोजन चाहिए",
            // Hindi romanized
            "khana", "khaana", "chahiye", "chaiye", "mujhe khana", "khana chahiye", "bhook", "bhuk",
            "bhukh", "bhookh", "bhook lagi", "bhookha", "roti", "bhojan", "madad chahiye",
            // Marathi Devanagari
            "जेवण", "अन्न", "भूक", "भुकेला", "भुकेली", "मला जेवण", "मला जेवण पाहिजे",
            "जेवण पाहिजे", "जेवण हवे", "अन्न पाहिजे", "अन्न हवे", "मदत पाहिजे", "भूक लागली",
            "खायला", "खायला पाहिजे",
            // Marathi romanized
            "jevan", "jevan pahije", "pahije", "paahije", "anna pahije", "mala jevan",
            "mala jevan pahije", "bhuk lagli", "bhukela", "khayla pahije", "madat pahije"
    );

    private VoiceFoodKeywordMatcher() {
    }

    public static boolean isFoodRequest(String text) {
        String normalized = normalize(text);
        if (normalized.isEmpty()) {
            return false;
        }
        for (String keyword : KEYWORDS) {
            String k = normalize(keyword);
            if (!k.isEmpty() && normalized.contains(k)) {
                return true;
            }
        }
        return false;
    }

    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text.toLowerCase(Locale.ROOT)
                .replaceAll("[.,!?;:'\"()]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }
}
