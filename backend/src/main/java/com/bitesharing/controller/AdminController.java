package com.bitesharing.controller;

import com.bitesharing.dto.ErrorResponse;
import com.bitesharing.service.AdminOperationsService;
import com.bitesharing.service.FraudDetectionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final FraudDetectionService fraudDetectionService;
    private final AdminOperationsService adminOperationsService;

    @GetMapping("/flagged-users")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> getFlaggedUsers() {
        return ResponseEntity.ok(fraudDetectionService.getFlaggedUsers());
    }

    @GetMapping("/active-deliveries")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> getActiveDeliveries() {
        return ResponseEntity.ok(adminOperationsService.getActiveDeliveries());
    }

    @GetMapping("/rescue-radar")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> getRescueRadar() {
        return ResponseEntity.ok(adminOperationsService.getRescueRadarItems());
    }

    @PostMapping("/rescue-radar/{donationId}/broadcast")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> broadcastRescueAlert(@PathVariable Long donationId) {
        try {
            return ResponseEntity.ok(adminOperationsService.broadcastRescueAlert(donationId));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(new ErrorResponse(e.getMessage(), "RESCUE_RADAR_ERROR"));
        }
    }
}
