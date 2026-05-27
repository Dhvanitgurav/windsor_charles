package com.bitesharing.controller;

import com.bitesharing.dto.ErrorResponse;
import com.bitesharing.dto.VoiceRequestDto;
import com.bitesharing.service.VoiceRequestService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/voice-request")
@RequiredArgsConstructor
public class VoiceRequestController {

    private final VoiceRequestService voiceRequestService;

    @PostMapping
    public ResponseEntity<?> createVoiceRequest(@RequestBody(required = false) VoiceRequestDto body) {
        if (body == null) {
            return ResponseEntity.badRequest()
                    .body(new ErrorResponse("Request body is required", "INVALID_REQUEST"));
        }
        try {
            return ResponseEntity.ok(voiceRequestService.submitVoiceRequest(body));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage(), "VOICE_REQUEST_ERROR"));
        }
    }
}
