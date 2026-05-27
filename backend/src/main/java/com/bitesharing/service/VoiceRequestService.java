package com.bitesharing.service;

import com.bitesharing.dto.VoiceRequestDto;
import com.bitesharing.model.Request;
import com.bitesharing.util.VoiceFoodKeywordMatcher;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class VoiceRequestService {

    private final RequestService requestService;
    private final NotificationService notificationService;

    @Transactional
    public Map<String, Object> submitVoiceRequest(VoiceRequestDto body) {
        String text = body.getText() == null ? "" : body.getText().trim();
        if (text.isEmpty()) {
            throw new RuntimeException("Please say or provide what you need.");
        }
        if (!VoiceFoodKeywordMatcher.isFoodRequest(text)) {
            throw new RuntimeException(
                    "Please mention food need clearly (e.g. खाना चाहिए, जेवण पाहिजे, khana chahiye, I need food).");
        }

        String source = body.getSource() == null || body.getSource().isBlank()
                ? "VOICE"
                : body.getSource().trim().toUpperCase();

        Request created = requestService.createVoiceFoodRequest(
                text,
                body.getLatitude(),
                body.getLongitude(),
                source
        );

        boolean locationCaptured = body.getLatitude() != null && body.getLongitude() != null;
        notificationService.sendVoiceFoodRequestAlert(created, body.getLatitude(), body.getLongitude(), text);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", true);
        response.put("message", "Voice request submitted successfully");
        response.put("requestId", created.getId());
        response.put("locationCaptured", locationCaptured);
        response.put("volunteersNotified", true);
        return response;
    }
}
