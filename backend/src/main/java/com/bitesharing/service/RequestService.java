package com.bitesharing.service;

import com.bitesharing.model.Donation;
import com.bitesharing.model.PointsHistory;
import com.bitesharing.model.Request;
import com.bitesharing.model.User;
import com.bitesharing.repository.DonationRepository;
import com.bitesharing.repository.RequestRepository;
import com.bitesharing.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RequestService {

    private static final List<Request.RequestStatus> ACTIVE_REQUEST_STATUSES = List.of(
            Request.RequestStatus.PENDING,
            Request.RequestStatus.ACCEPTED,
            Request.RequestStatus.ASSIGNED,
            Request.RequestStatus.PICKED_UP,
            Request.RequestStatus.COMPOST_PICKED_UP,
            Request.RequestStatus.COMPOSTING
    );

    private final RequestRepository requestRepository;
    private final DonationRepository donationRepository;
    private final UserRepository userRepository;
    private final GamificationService gamificationService;
    private final FraudDetectionService fraudDetectionService;
    private final NotificationService notificationService;
    private final TwilioSmsSender twilioSmsSender;

    @Transactional
    public Request createRequest(Long donationId, Long requesterId, Request.RequesterType requesterType) {
        Donation donation = null;
        if (donationId != null) {
            donation = donationRepository.findById(donationId)
                    .orElseThrow(() -> new RuntimeException("Donation not found"));
            assertDonationClaimable(donation);
            assertNoActiveRequestForDonation(donationId, null);
        }

        User requester = null;
        if (requesterId != null) {
            requester = userRepository.findById(requesterId)
                    .orElseThrow(() -> new RuntimeException("Requester not found"));
        }

        Request request = new Request();
        request.setDonation(donation);
        request.setRequester(requester);
        request.setRequesterType(requesterType);
        request.setQrToken(UUID.randomUUID().toString());
        request.setPickupAddress(donation != null ? donation.getAddress() : null);
        if (requester != null && requester.getAddress() != null && !requester.getAddress().isBlank()) {
            request.setDeliveryAddress(requester.getAddress());
        } else if (donation != null) {
            request.setDeliveryAddress(donation.getAddress());
        }

        boolean autoAccept = donation != null && (
                requesterType == Request.RequesterType.NGO
                        || requesterType == Request.RequesterType.COMPOST_AGENCY
        );
        if (autoAccept) {
            request.setStatus(Request.RequestStatus.ACCEPTED);
            donation.setStatus(Donation.DonationStatus.ASSIGNED);
            donationRepository.save(donation);
        } else {
            request.setStatus(Request.RequestStatus.PENDING);
        }

        return requestRepository.save(request);
    }

    @Transactional
    public Request acceptRequest(Long requestId) {
        Request request = requestRepository.findByIdForUpdate(requestId)
                .orElseThrow(() -> new RuntimeException("Request not found"));
        if (request.getStatus() == Request.RequestStatus.ACCEPTED
                || request.getStatus() == Request.RequestStatus.ASSIGNED) {
            return request;
        }
        if (request.getStatus() != Request.RequestStatus.PENDING) {
            throw new RuntimeException("Only pending requests can be accepted");
        }
        if (request.getDonation() != null) {
            assertNoActiveRequestForDonation(request.getDonation().getId(), requestId);
            if (request.getDonation().getStatus() == Donation.DonationStatus.AVAILABLE
                    || request.getDonation().getStatus() == Donation.DonationStatus.PENDING) {
                request.getDonation().setStatus(Donation.DonationStatus.ASSIGNED);
                donationRepository.save(request.getDonation());
            }
        }
        request.setStatus(Request.RequestStatus.ACCEPTED);
        return requestRepository.save(request);
    }

    @Transactional
    public Request assignDonation(Long requestId, Long donationId) {
        Request request = requestRepository.findByIdForUpdate(requestId)
                .orElseThrow(() -> new RuntimeException("Request not found"));
        if (request.getStatus() != Request.RequestStatus.ACCEPTED && request.getStatus() != Request.RequestStatus.PENDING) {
            throw new RuntimeException("Request must be pending or accepted before assigning a donation");
        }
        Donation donation = donationRepository.findById(donationId)
                .orElseThrow(() -> new RuntimeException("Donation not found"));
        assertDonationClaimable(donation);
        assertNoActiveRequestForDonation(donationId, requestId);
        request.setDonation(donation);
        request.setPickupAddress(donation.getAddress());
        donation.setStatus(Donation.DonationStatus.ASSIGNED);
        donationRepository.save(donation);
        if (request.getStatus() == Request.RequestStatus.PENDING) {
            request.setStatus(Request.RequestStatus.ACCEPTED);
        }
        return requestRepository.save(request);
    }

    @Transactional
    public Request createRequestFromSignal(Long donationId, Request.RequesterType requesterType, String signal) {
        Donation donation = donationId == null
                ? donationRepository.findByStatus(Donation.DonationStatus.AVAILABLE).stream().findFirst()
                .orElse(null)
                : donationRepository.findById(donationId).orElseThrow(() -> new RuntimeException("Donation not found"));
        if (donation == null) {
            throw new RuntimeException("No pending donation available right now. Please try again soon.");
        }
        assertNoActiveRequestForDonation(donation.getId(), null);
        User ngo = userRepository.findByUserTypeAndStatus(User.UserType.NGO, User.UserStatus.APPROVED).stream()
                .findFirst()
                .orElseThrow(() -> new RuntimeException("No NGO available"));
        Request request = new Request();
        request.setDonation(donation);
        request.setRequester(ngo);
        request.setRequesterType(requesterType);
        request.setStatus(Request.RequestStatus.ACCEPTED);
        request.setQrToken(UUID.randomUUID().toString());
        request.setPickupAddress(donation.getAddress());
        request.setDeliveryAddress(signal + " request");
        donation.setStatus(Donation.DonationStatus.ASSIGNED);
        donationRepository.save(donation);
        return requestRepository.save(request);
    }

    /**
     * Anonymous voice food request from homepage — no login, no NGO required at submit time.
     * Optionally links an available donation when one exists; otherwise stores GPS + spoken text only.
     */
    @Transactional
    public Request createVoiceFoodRequest(String text, Double latitude, Double longitude, String source) {
        String safeSource = source == null || source.isBlank() ? "VOICE" : source.trim();
        Request request = new Request();
        request.setRequester(null);
        request.setRequesterType(Request.RequesterType.NEEDY);
        request.setStatus(Request.RequestStatus.PENDING);
        request.setQrToken(UUID.randomUUID().toString());
        request.setDeliveryAddress(buildVoiceDeliveryAddress(text, latitude, longitude, safeSource));
        // Do not auto-link donations — NGO assigns after accept to avoid double-booking.

        return requestRepository.save(request);
    }

    private static String buildVoiceDeliveryAddress(String text, Double latitude, Double longitude, String source) {
        String locationPart = (latitude != null && longitude != null)
                ? String.format("lat=%.6f,lng=%.6f", latitude, longitude)
                : "location-unavailable";
        return source + "|" + (text == null ? "" : text.trim()) + "|" + locationPart;
    }

    @Transactional
    public Request verifyQr(Long requestId, String token, String stage) {
        Request request = getRequestById(requestId);
        String t = token == null ? "" : token.trim();
        if (request.getQrToken() == null || !request.getQrToken().equals(t)) {
            throw new RuntimeException("Invalid QR token");
        }
        if ("PICKUP".equalsIgnoreCase(stage)) {
            if (request.getStatus() != Request.RequestStatus.ASSIGNED) {
                throw new RuntimeException("Pickup QR applies only when a volunteer is assigned (ASSIGNED).");
            }
            request.setPickupQrVerified(true);
            request.setStatus(Request.RequestStatus.PICKED_UP);
            request.setHandoffAttestation(computeHandoffAttestation(request.getId(), t));
            if (request.getDonation() != null) {
                request.getDonation().setStatus(Donation.DonationStatus.PICKED_UP);
                donationRepository.save(request.getDonation());
            }
        } else if ("DELIVERY".equalsIgnoreCase(stage)) {
            if (request.getStatus() != Request.RequestStatus.PICKED_UP) {
                throw new RuntimeException("Verify pickup first: delivery QR is valid only after PICKED_UP.");
            }
            request.setDeliveryQrVerified(true);
        } else {
            throw new RuntimeException("Unsupported QR stage. Use PICKUP or DELIVERY.");
        }
        return requestRepository.save(request);
    }

    private void assertNoActiveRequestForDonation(Long donationId, Long excludeRequestId) {
        if (donationId == null) {
            return;
        }
        List<Request> active = requestRepository.findByDonationId(donationId).stream()
                .filter(r -> ACTIVE_REQUEST_STATUSES.contains(r.getStatus()))
                .filter(r -> excludeRequestId == null || !r.getId().equals(excludeRequestId))
                .toList();
        if (!active.isEmpty()) {
            throw new RuntimeException("This donation already has an active request (#" + active.get(0).getId() + ")");
        }
    }

    private static void assertDonationClaimable(Donation donation) {
        Donation.DonationStatus s = donation.getStatus();
        if (s != Donation.DonationStatus.AVAILABLE && s != Donation.DonationStatus.PENDING) {
            throw new RuntimeException("Donation is not available");
        }
    }

    private static String computeHandoffAttestation(Long requestId, String qrToken) {
        try {
            String payload = requestId + "|" + qrToken + "|" + System.currentTimeMillis();
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            return null;
        }
    }

    public Map<String, Object> getProofFingerprint(Long requestId) {
        Request request = getRequestById(requestId);
        String payload = String.join("|",
                String.valueOf(request.getId()),
                Objects.toString(request.getQrToken(), ""),
                Objects.toString(request.getStatus(), ""),
                String.valueOf(request.isPickupQrVerified()),
                String.valueOf(request.isDeliveryQrVerified()),
                Objects.toString(request.getDeliveryProofUrl(), ""),
                Objects.toString(request.getCompostProofUrl(), ""),
                Objects.toString(request.getDeliveredAt(), ""),
                Objects.toString(request.getCompostedAt(), ""),
                Objects.toString(request.getHandoffAttestation(), "")
        );
        String fingerprint = computeSha256(payload);
        return Map.of(
                "requestId", request.getId(),
                "status", request.getStatus().name(),
                "pickupQrVerified", request.isPickupQrVerified(),
                "deliveryQrVerified", request.isDeliveryQrVerified(),
                "fingerprint", fingerprint,
                "description", "SHA-256 audit hash over request ID, QR token, status, verification flags, proof URLs, timestamps, and handoff attestation."
        );
    }

    public List<Map<String, Object>> getChainOfCustody(Long requestId) {
        Request request = getRequestById(requestId);
        List<Map<String, Object>> events = new ArrayList<>();
        addEvent(events, "CREATED", request.getCreatedAt(), "Request registered", request.getRequesterType() != null ? request.getRequesterType().name() : "SYSTEM");
        if (request.getStatus() != Request.RequestStatus.PENDING) {
            addEvent(events, "ACCEPTED", request.getUpdatedAt(), "NGO or system accepted the request", "NGO");
        }
        if (request.getAssignedVolunteer() != null) {
            addEvent(events, "VOLUNTEER_ASSIGNED", request.getUpdatedAt(),
                    "Volunteer " + request.getAssignedVolunteer().getFullName() + " assigned", "VOLUNTEER");
        }
        if (request.isPickupQrVerified()) {
            addEvent(events, "PICKUP_VERIFIED", request.getUpdatedAt(), "Pickup QR scanned at donor", "VOLUNTEER");
        }
        if (request.getStatus() == Request.RequestStatus.PICKED_UP
                || request.getStatus() == Request.RequestStatus.DELIVERED
                || request.getStatus() == Request.RequestStatus.COMPLETED) {
            addEvent(events, "IN_TRANSIT", request.getUpdatedAt(), "Food picked up and in transit", "VOLUNTEER");
        }
        if (request.isDeliveryQrVerified()) {
            addEvent(events, "DELIVERY_QR_VERIFIED", request.getUpdatedAt(), "Delivery QR verified at recipient", "VOLUNTEER");
        }
        if (request.getDeliveredAt() != null) {
            addEvent(events, "DELIVERED", request.getDeliveredAt(), "Delivery completed with proof", "VOLUNTEER");
        }
        if (request.getCompostedAt() != null) {
            addEvent(events, "COMPOSTED", request.getCompostedAt(), "Composting completed with proof", "COMPOST");
        }
        return events;
    }

    private static void addEvent(List<Map<String, Object>> events, String type, LocalDateTime at, String detail, String actor) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", type);
        event.put("timestamp", at);
        event.put("detail", detail);
        event.put("actor", actor);
        events.add(event);
    }

    private static String computeSha256(String payload) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new RuntimeException("Could not compute fingerprint");
        }
    }

    public List<Request> getAllRequests() {
        return requestRepository.findAll().stream()
                .sorted(Comparator.comparing(Request::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())).reversed())
                .toList();
    }

    public List<Request> getClaimableRequestsForVolunteers() {
        return requestRepository.findByStatusAndAssignedVolunteerIsNull(Request.RequestStatus.ACCEPTED).stream()
                .filter(r -> r.getDonation() != null)
                .sorted(Comparator.comparing(Request::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())).reversed())
                .toList();
    }

    public List<Request> getRequestsByRequester(Long requesterId) {
        return requestRepository.findByRequesterId(requesterId).stream()
                .sorted(Comparator.comparing(Request::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())).reversed())
                .toList();
    }

    public List<Request> getRequestsByVolunteer(Long volunteerId) {
        return requestRepository.findByAssignedVolunteerId(volunteerId).stream()
                .sorted(Comparator.comparing(Request::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())).reversed())
                .toList();
    }

    public List<Request> getRequestsByDonation(Long donationId) {
        return requestRepository.findByDonationId(donationId);
    }

    public List<Request> getRequestsByStatus(Request.RequestStatus status) {
        return requestRepository.findByStatus(status).stream()
                .sorted(Comparator.comparing(Request::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())).reversed())
                .toList();
    }

    public List<Request> getRequestsByDonor(Long donorId) {
        return requestRepository.findByDonationDonorId(donorId);
    }

    public Request getRequestById(Long id) {
        return requestRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Request not found"));
    }

    @Transactional
    public Request assignVolunteer(Long requestId, Long volunteerId) {
        Request request = requestRepository.findByIdForUpdate(requestId)
                .orElseThrow(() -> new RuntimeException("Request not found"));
        User volunteer = userRepository.findById(volunteerId)
                .orElseThrow(() -> new RuntimeException("Volunteer not found"));

        if (volunteer.getUserType() != User.UserType.VOLUNTEER) {
            throw new RuntimeException("User is not a volunteer");
        }

        if (request.getStatus() != Request.RequestStatus.ACCEPTED && request.getStatus() != Request.RequestStatus.ASSIGNED) {
            throw new RuntimeException("Request must be accepted by an NGO before a volunteer can claim it");
        }

        if (request.getAssignedVolunteer() != null) {
            if (!request.getAssignedVolunteer().getId().equals(volunteerId)) {
                throw new RuntimeException("Request already assigned to another volunteer");
            }
            return request;
        }

        request.setAssignedVolunteer(volunteer);
        request.setStatus(Request.RequestStatus.ASSIGNED);
        Request saved = requestRepository.save(request);

        notifyVolunteerAssigned(saved);
        return saved;
    }

    private void notifyVolunteerAssigned(Request request) {
        notificationService.sendVolunteerAssignedNotification(request);
        String phone = request.getRequesterPhone();
        if (phone == null && request.getRequester() != null) {
            phone = request.getRequester().getPhone();
        }
        if (phone != null && !phone.isBlank()) {
            String food = request.getDonation() != null ? request.getDonation().getFoodName() : "meal";
            twilioSmsSender.sendSms(phone,
                    "ShareBite: A volunteer is on the way with your " + food + ". Track live in the app.");
        }
    }

    @Transactional
    public Request updateRequestStatus(Long id, Request.RequestStatus status) {
        return updateRequestStatus(id, status, null, null, null, null);
    }

    @Transactional
    public Request updateRequestStatus(Long id, Request.RequestStatus status, String deliveryProofUrl, String deliveryProofNote) {
        return updateRequestStatus(id, status, deliveryProofUrl, deliveryProofNote, null, null);
    }

    @Transactional
    public Request updateRequestStatus(
            Long id,
            Request.RequestStatus status,
            String deliveryProofUrl,
            String deliveryProofNote,
            String compostProofUrl,
            String compostProofNote) {
        Request request = getRequestById(id);
        Request.RequestStatus oldStatus = request.getStatus();

        if (status == Request.RequestStatus.PICKED_UP) {
            if (request.getStatus() != Request.RequestStatus.ASSIGNED) {
                throw new RuntimeException("Only assigned requests can be marked picked up");
            }
            request.setStatus(status);
            if (request.getDonation() != null) {
                request.getDonation().setStatus(Donation.DonationStatus.PICKED_UP);
                donationRepository.save(request.getDonation());
            }
        } else if (status == Request.RequestStatus.DELIVERED) {
            if (request.getStatus() != Request.RequestStatus.PICKED_UP) {
                throw new RuntimeException("Mark picked up (or scan pickup QR) before delivery");
            }
            if (!request.isDeliveryQrVerified()) {
                throw new RuntimeException("Scan delivery QR at the recipient before confirming delivery");
            }
            request.setStatus(status);
            request.setDeliveredAt(LocalDateTime.now());
            if (deliveryProofUrl != null && !deliveryProofUrl.isBlank()) {
                request.setDeliveryProofUrl(deliveryProofUrl);
            }
            if (deliveryProofNote != null && !deliveryProofNote.isBlank()) {
                request.setDeliveryProofNote(deliveryProofNote.trim());
            }
            if (request.getDonation() != null) {
                request.getDonation().setStatus(Donation.DonationStatus.DELIVERED);
                donationRepository.save(request.getDonation());
            }
        } else if (status == Request.RequestStatus.COMPLETED) {
            if (request.getStatus() != Request.RequestStatus.DELIVERED && request.getStatus() != Request.RequestStatus.COMPOSTED) {
                throw new RuntimeException("Only delivered or composted requests can be completed");
            }
            request.setStatus(status);
        } else if (status == Request.RequestStatus.CANCELLED) {
            request.setStatus(status);
            if (request.getDonation() != null && request.getDonation().getStatus() == Donation.DonationStatus.ASSIGNED) {
                request.getDonation().setStatus(Donation.DonationStatus.AVAILABLE);
                donationRepository.save(request.getDonation());
            }
        } else if (status == Request.RequestStatus.COMPOSTED) {
            if (compostProofUrl == null || compostProofUrl.isBlank()) {
                throw new RuntimeException("Compost proof image is required");
            }
            request.setStatus(status);
            request.setCompostedAt(LocalDateTime.now());
            request.setCompostProofUrl(compostProofUrl);
            if (compostProofNote != null && !compostProofNote.isBlank()) {
                request.setCompostProofNote(compostProofNote.trim());
            }
            if (request.getDonation() != null) {
                request.getDonation().setStatus(Donation.DonationStatus.COMPOSTED);
                donationRepository.save(request.getDonation());
            }
        } else {
            throw new RuntimeException("Status change not allowed via this endpoint: " + status);
        }

        Request savedRequest = requestRepository.save(request);

        if (status == Request.RequestStatus.DELIVERED && oldStatus != Request.RequestStatus.DELIVERED) {
            notificationService.sendDeliveryCompletedNotification(savedRequest);
            if (savedRequest.getAssignedVolunteer() != null) {
                String foodLabel = savedRequest.getDonation() != null
                        ? savedRequest.getDonation().getFoodName()
                        : "delivery";
                gamificationService.addPoints(savedRequest.getAssignedVolunteer().getId(), 15,
                        "Completed delivery for: " + foodLabel,
                        PointsHistory.RelatedEntityType.DELIVERY, savedRequest.getId());
            }
            if (savedRequest.getRequester() != null) {
                fraudDetectionService.evaluateDeliveryProofRisk(savedRequest.getRequester().getId());
            }
        }

        if (status == Request.RequestStatus.COMPLETED && oldStatus != Request.RequestStatus.COMPLETED) {
            if (savedRequest.getAssignedVolunteer() != null) {
                String foodLabel = savedRequest.getDonation() != null
                        ? savedRequest.getDonation().getFoodName()
                        : "request";
                gamificationService.addPoints(savedRequest.getAssignedVolunteer().getId(), 10,
                        "Completed request: " + foodLabel,
                        PointsHistory.RelatedEntityType.DELIVERY, savedRequest.getId());
            }
        }

        if (status == Request.RequestStatus.COMPOSTED && oldStatus != Request.RequestStatus.COMPOSTED) {
            if (savedRequest.getRequester() != null) {
                String foodLabel = savedRequest.getDonation() != null
                        ? savedRequest.getDonation().getFoodName()
                        : "donation";
                gamificationService.addPoints(savedRequest.getRequester().getId(), 20,
                        "Composted: " + foodLabel,
                        PointsHistory.RelatedEntityType.COMPOST, savedRequest.getId());
            }
        }

        return savedRequest;
    }
}
