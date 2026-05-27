package com.bitesharing.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ActiveDeliveryDto {
    private Long requestId;
    private Long donationId;
    private String volunteerName;
    private Long volunteerId;
    private String requestStatus;
    private String foodName;
    private Double latitude;
    private Double longitude;
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime lastUpdated;
}
