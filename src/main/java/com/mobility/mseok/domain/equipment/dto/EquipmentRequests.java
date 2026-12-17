
package com.mobility.mseok.domain.equipment.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public final class EquipmentRequests {

    private EquipmentRequests() {
    }

    public enum OperatingStatus {
        NORMAL,
        WARNING,
        FAULT,
        STOPPED
    }

    public enum Metric {
        TEMP,
        PRESSURE,
        CHEMICAL,
        FLOW
    }

    public enum PredictionStatus {
        ALL,
        NORMAL,
        WARNING,
        PREDICTED_FAILURE
    }

    public record Telemetry(@NotNull OffsetDateTime measuredAt,
            @NotNull @Digits(integer = 5, fraction = 3) BigDecimal temperatureC,
            @NotNull @PositiveOrZero @Digits(integer = 5, fraction = 3) BigDecimal pressureMpa,
            @NotNull @PositiveOrZero @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal chemicalRemainPct,
            @NotNull @PositiveOrZero @Digits(integer = 7, fraction = 3) BigDecimal flowRateLpm,
            @NotNull OperatingStatus operatingStatus) {
    }

    public record Inspection(@NotNull @FutureOrPresent LocalDate scheduledDate,
            @NotBlank @Size(max = 50) String assigneeName, @Size(max = 255) String note) {
    }

    public record Maintenance(@NotNull @PastOrPresent LocalDate performedDate,
            @NotBlank @Size(max = 255) String workDescription, @NotBlank @Size(max = 50) String result) {
    }
}
