package com.bitesharing.service;

import com.bitesharing.model.Request;
import com.bitesharing.repository.RequestRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CompostService {

    private final RequestRepository requestRepository;
    private final RequestService requestService;

    private static final List<Request.RequestStatus> TERMINAL_COMPOST_STATUSES = List.of(
            Request.RequestStatus.COMPOSTED,
            Request.RequestStatus.COMPLETED,
            Request.RequestStatus.CANCELLED
    );

    public List<Request> getCompostRequestsForUser(Long requesterId) {
        return requestRepository.findByRequesterId(requesterId).stream()
                .filter(r -> r.getRequesterType() == Request.RequesterType.COMPOST_AGENCY)
                .filter(r -> !TERMINAL_COMPOST_STATUSES.contains(r.getStatus()))
                .sorted(Comparator.comparing(Request::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())).reversed())
                .toList();
    }

    public List<Request> getCompostHistoryForUser(Long requesterId) {
        return requestRepository.findByRequesterId(requesterId).stream()
                .filter(r -> r.getRequesterType() == Request.RequesterType.COMPOST_AGENCY)
                .filter(r -> TERMINAL_COMPOST_STATUSES.contains(r.getStatus()))
                .sorted(Comparator.comparing(Request::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())).reversed())
                .toList();
    }

    @Transactional
    public Request updateCompostStatus(Long id, String status, String proofUrl) {
        Request.RequestStatus next = mapStatus(status);
        if (next == Request.RequestStatus.COMPOSTED && (proofUrl == null || proofUrl.isBlank())) {
            throw new RuntimeException("Compost proof image is required");
        }
        return requestService.updateRequestStatus(
                id,
                next,
                null,
                null,
                proofUrl,
                null
        );
    }

    private Request.RequestStatus mapStatus(String status) {
        return switch (status.toUpperCase()) {
            case "PICKED_UP" -> Request.RequestStatus.COMPOST_PICKED_UP;
            case "COMPOSTING" -> Request.RequestStatus.COMPOSTING;
            case "COMPOSTED", "COMPLETED" -> Request.RequestStatus.COMPOSTED;
            default -> throw new RuntimeException("Unsupported compost status");
        };
    }
}
