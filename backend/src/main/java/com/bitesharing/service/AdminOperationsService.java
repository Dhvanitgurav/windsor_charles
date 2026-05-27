package com.bitesharing.service;

import com.bitesharing.dto.ActiveDeliveryDto;
import com.bitesharing.dto.RescueRadarItemDto;
import com.bitesharing.model.Donation;
import com.bitesharing.model.Request;
import com.bitesharing.model.Tracking;
import com.bitesharing.repository.DonationRepository;
import com.bitesharing.repository.RequestRepository;
import com.bitesharing.repository.TrackingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
public class AdminOperationsService {

    private static final List<Request.RequestStatus> ACTIVE_DELIVERY_STATUSES = List.of(
            Request.RequestStatus.ASSIGNED,
            Request.RequestStatus.PICKED_UP
    );

    private static final List<Donation.DonationStatus> RESCUE_STATUSES = List.of(
            Donation.DonationStatus.AVAILABLE,
            Donation.DonationStatus.PENDING
    );

    private final RequestRepository requestRepository;
    private final DonationRepository donationRepository;
    private final TrackingRepository trackingRepository;
    private final ExpiryRiskService expiryRiskService;
    private final NotificationService notificationService;

    /** Throttle repeated rescue blasts per donation (15 minutes). */
    private final Map<Long, Long> rescueBlastCooldownMs = new ConcurrentHashMap<>();

    public List<ActiveDeliveryDto> getActiveDeliveries() {
        return requestRepository.findByStatusIn(ACTIVE_DELIVERY_STATUSES).stream()
                .filter(r -> r.getAssignedVolunteer() != null)
                .map(this::toActiveDeliveryDto)
                .sorted(Comparator.comparing(ActiveDeliveryDto::getLastUpdated,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    public List<RescueRadarItemDto> getRescueRadarItems() {
        return donationRepository.findByStatusIn(RESCUE_STATUSES).stream()
                .filter(this::isRescueCandidate)
                .map(this::toRescueRadarItem)
                .sorted(Comparator.comparingLong(RescueRadarItemDto::getRemainingMinutes))
                .toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> broadcastRescueAlert(Long donationId) {
        Donation donation = donationRepository.findById(donationId)
                .orElseThrow(() -> new RuntimeException("Donation not found"));
        if (!RESCUE_STATUSES.contains(donation.getStatus())) {
            throw new RuntimeException("Donation is no longer available for rescue");
        }
        long now = System.currentTimeMillis();
        Long lastBlast = rescueBlastCooldownMs.get(donationId);
        if (lastBlast != null && now - lastBlast < 15 * 60 * 1000L) {
            long waitMin = (15 * 60 * 1000L - (now - lastBlast)) / 60000L + 1;
            throw new RuntimeException("Rescue alert was sent recently. Try again in ~" + waitMin + " min.");
        }
        rescueBlastCooldownMs.put(donationId, now);
        notificationService.sendRescueRadarAlert(donation);
        return Map.of(
                "donationId", donationId,
                "status", "broadcast",
                "remainingMinutes", expiryRiskService.getRemainingMinutes(donation),
                "riskLevel", expiryRiskService.getRiskLevel(donation)
        );
    }

    private boolean isRescueCandidate(Donation donation) {
        long remaining = expiryRiskService.getRemainingMinutes(donation);
        if (remaining <= 0) {
            return false;
        }
        String risk = expiryRiskService.getRiskLevel(donation);
        return "HIGH".equals(risk) || "MEDIUM".equals(risk);
    }

    private ActiveDeliveryDto toActiveDeliveryDto(Request request) {
        Tracking latest = trackingRepository.findFirstByRequestIdOrderByTimestampDesc(request.getId());
        return ActiveDeliveryDto.builder()
                .requestId(request.getId())
                .donationId(request.getDonation() != null ? request.getDonation().getId() : null)
                .volunteerId(request.getAssignedVolunteer().getId())
                .volunteerName(request.getAssignedVolunteer().getFullName())
                .requestStatus(request.getStatus().name())
                .foodName(request.getDonation() != null ? request.getDonation().getFoodName() : "Delivery")
                .latitude(latest != null ? latest.getLatitude() : null)
                .longitude(latest != null ? latest.getLongitude() : null)
                .lastUpdated(latest != null ? latest.getTimestamp() : request.getUpdatedAt())
                .build();
    }

    private RescueRadarItemDto toRescueRadarItem(Donation donation) {
        return RescueRadarItemDto.builder()
                .donationId(donation.getId())
                .foodName(donation.getFoodName())
                .donorName(donation.getDonor() != null ? donation.getDonor().getFullName() : "Hotel")
                .quantity(donation.getQuantity())
                .donationType(donation.getDonationType() != null ? donation.getDonationType().name() : null)
                .address(donation.getAddress())
                .latitude(donation.getLatitude())
                .longitude(donation.getLongitude())
                .remainingMinutes(expiryRiskService.getRemainingMinutes(donation))
                .riskLevel(expiryRiskService.getRiskLevel(donation))
                .expiryDate(donation.getExpiryDate())
                .build();
    }
}
