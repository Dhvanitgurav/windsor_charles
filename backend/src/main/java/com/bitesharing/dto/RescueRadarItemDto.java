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
public class RescueRadarItemDto {
    private Long donationId;
    private String foodName;
    private String donorName;
    private Integer quantity;
    private String donationType;
    private String address;
    private Double latitude;
    private Double longitude;
    private long remainingMinutes;
    private String riskLevel;
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    private LocalDateTime expiryDate;
}
