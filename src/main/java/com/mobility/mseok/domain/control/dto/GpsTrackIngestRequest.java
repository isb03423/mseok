package com.mobility.mseok.domain.control.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** GPS 기기가 측정한 WGS84 좌표, 측정 시각, 속도(km/h)를 전달한다. */
public record GpsTrackIngestRequest(
        @NotNull @Positive Long vehicleId,
        @NotNull @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
        @NotNull @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude,
        @NotNull OffsetDateTime recordedAt,
        @DecimalMin("0") @DecimalMax("9999.99") BigDecimal speedKmh) {
}
