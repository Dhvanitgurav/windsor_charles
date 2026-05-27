package com.bitesharing.controller;

import com.bitesharing.dto.LiveTrackingUpdateDto;
import com.bitesharing.model.Tracking;
import com.bitesharing.model.Request;
import com.bitesharing.model.User;
import com.bitesharing.repository.RequestRepository;
import com.bitesharing.repository.TrackingRepository;
import com.bitesharing.repository.UserRepository;
import com.bitesharing.service.GeocodingService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/tracking")
@RequiredArgsConstructor
public class TrackingController {

    private final TrackingRepository trackingRepository;
    private final RequestRepository requestRepository;
    private final UserRepository userRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final GeocodingService geocodingService;

    private static final Duration MIN_PUSH_INTERVAL = Duration.ofSeconds(2);

    @PostMapping
    public ResponseEntity<?> updateLocation(
            @RequestParam Long requestId,
            @RequestParam(required = false) Double latitude,
            @RequestParam(required = false) Double longitude,
            @RequestParam(required = false) String address,
            Authentication authentication) {
        try {
            if (authentication == null || authentication.getName() == null) {
                return ResponseEntity.status(401).build();
            }

            User actor = userRepository.findByUsername(authentication.getName())
                    .orElseThrow(() -> new RuntimeException("Volunteer not found"));
            if (actor.getUserType() != User.UserType.VOLUNTEER) {
                return ResponseEntity.status(403).build();
            }

            Request request = requestRepository.findById(requestId)
                    .orElseThrow(() -> new RuntimeException("Request not found"));
            if (request.getAssignedVolunteer() == null || !request.getAssignedVolunteer().getId().equals(actor.getId())) {
                return ResponseEntity.status(403).build();
            }

            double resolvedLat = latitude != null ? latitude : Double.NaN;
            double resolvedLng = longitude != null ? longitude : Double.NaN;

            if (!isValidCoordinate(resolvedLat, resolvedLng) && address != null && !address.isBlank()) {
                double[] coords = geocodingService.geocode(address);
                if (coords != null) {
                    resolvedLat = coords[0];
                    resolvedLng = coords[1];
                }
            }

            if (!isValidCoordinate(resolvedLat, resolvedLng)) {
                return ResponseEntity.badRequest().body(Map.of(
                        "message", "Provide GPS coordinates or a valid address/location name"
                ));
            }

            Tracking last = trackingRepository.findFirstByRequestIdAndVolunteerIdOrderByTimestampDesc(requestId, actor.getId());
            if (last != null && last.getTimestamp() != null) {
                LocalDateTime cutoff = LocalDateTime.now().minus(MIN_PUSH_INTERVAL);
                if (last.getTimestamp().isAfter(cutoff)) {
                    messagingTemplate.convertAndSend("/topic/tracking/" + requestId, last);
                    messagingTemplate.convertAndSend("/topic/admin/live-tracking", toLiveUpdate(last, request));
                    return ResponseEntity.ok(last);
                }
            }

            Tracking tracking = new Tracking();
            tracking.setRequest(request);
            tracking.setVolunteer(actor);
            tracking.setLatitude(resolvedLat);
            tracking.setLongitude(resolvedLng);

            tracking = trackingRepository.save(tracking);
            messagingTemplate.convertAndSend("/topic/tracking/" + requestId, tracking);
            messagingTemplate.convertAndSend("/topic/admin/live-tracking", toLiveUpdate(tracking, request));

            return ResponseEntity.ok(tracking);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/geocode")
    public ResponseEntity<?> geocodeAddress(@RequestParam String address) {
        double[] coords = geocodingService.geocode(address);
        if (coords == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "Could not resolve address"));
        }
        return ResponseEntity.ok(Map.of("latitude", coords[0], "longitude", coords[1]));
    }

    private static boolean isValidCoordinate(double lat, double lng) {
        return Double.isFinite(lat) && Double.isFinite(lng)
                && lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180;
    }

    private static LiveTrackingUpdateDto toLiveUpdate(Tracking tracking, Request request) {
        return LiveTrackingUpdateDto.builder()
                .requestId(request.getId())
                .trackingId(tracking.getId())
                .volunteerId(tracking.getVolunteer() != null ? tracking.getVolunteer().getId() : null)
                .volunteerName(tracking.getVolunteer() != null ? tracking.getVolunteer().getFullName() : null)
                .requestStatus(request.getStatus() != null ? request.getStatus().name() : null)
                .foodName(request.getDonation() != null ? request.getDonation().getFoodName() : "Delivery")
                .latitude(tracking.getLatitude())
                .longitude(tracking.getLongitude())
                .timestamp(tracking.getTimestamp())
                .build();
    }

    @GetMapping("/request/{requestId}")
    public ResponseEntity<?> getTrackingByRequest(
            @PathVariable Long requestId,
            Authentication authentication) {
        if (!canViewTracking(requestId, authentication)) {
            return ResponseEntity.status(403).build();
        }
        return ResponseEntity.ok(trackingRepository.findByRequestIdOrderByTimestampDesc(requestId));
    }

    @GetMapping("/request/{requestId}/latest")
    public ResponseEntity<?> getLatestTracking(
            @PathVariable Long requestId,
            Authentication authentication) {
        if (!canViewTracking(requestId, authentication)) {
            return ResponseEntity.status(403).build();
        }
        Tracking tracking = trackingRepository.findFirstByRequestIdOrderByTimestampDesc(requestId);
        if (tracking != null) {
            return ResponseEntity.ok(tracking);
        }
        return ResponseEntity.notFound().build();
    }

    private boolean canViewTracking(Long requestId, Authentication authentication) {
        if (authentication == null || authentication.getName() == null) {
            return false;
        }
        User actor = userRepository.findByUsername(authentication.getName()).orElse(null);
        if (actor == null) {
            return false;
        }
        if (actor.getUserType() == User.UserType.ADMIN) {
            return true;
        }
        Request request = requestRepository.findById(requestId).orElse(null);
        if (request == null) {
            return false;
        }
        if (request.getAssignedVolunteer() != null
                && request.getAssignedVolunteer().getId().equals(actor.getId())) {
            return true;
        }
        if (request.getRequester() != null && request.getRequester().getId().equals(actor.getId())) {
            return true;
        }
        if (actor.getUserType() == User.UserType.NGO || actor.getUserType() == User.UserType.HOTEL) {
            return true;
        }
        return false;
    }
}
