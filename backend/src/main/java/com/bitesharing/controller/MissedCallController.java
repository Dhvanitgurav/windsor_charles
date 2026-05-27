package com.bitesharing.controller;

import com.bitesharing.model.Request;
import com.bitesharing.service.RequestService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class MissedCallController {

    private final RequestService requestService;

    @Value("${sharebite.missed-call.secret:}")
    private String missedCallSecret;

    @PostMapping("/missed-call")
    public ResponseEntity<?> createByMissedCall(
            @RequestParam(required = false) Long donationId,
            @RequestHeader(value = "X-ShareBite-Secret", required = false) String secretHeader,
            @RequestParam(value = "secret", required = false) String secretParam) {
        if (missedCallSecret != null && !missedCallSecret.isBlank()) {
            String provided = secretHeader != null && !secretHeader.isBlank() ? secretHeader : secretParam;
            if (provided == null || !missedCallSecret.equals(provided)) {
                return ResponseEntity.status(403).body(java.util.Map.of("message", "Forbidden"));
            }
        }
        try {
            Request created = requestService.createRequestFromSignal(
                    donationId,
                    Request.RequesterType.NEEDY,
                    "MISSED-CALL"
            );
            return ResponseEntity.ok(created);
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(java.util.Map.of("message", e.getMessage()));
        }
    }
}
