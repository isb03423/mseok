package com.mobility.mseok.domain.control.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record GpsTrackIngestResponse(
        long trackId,
        long vehicleId,
        BigDecimal latitude,
        BigDecimal longitude,
        OffsetDateTime recordedAt,
        OffsetDateTime receivedAt,
        BigDecimal speedKmh,
        String source) {
}
