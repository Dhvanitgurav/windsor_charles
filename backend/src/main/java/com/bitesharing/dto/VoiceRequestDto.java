package com.bitesharing.dto;

import lombok.Data;

@Data
public class VoiceRequestDto {
    private String text;
    private Double latitude;
    private Double longitude;
    private String source;
}
