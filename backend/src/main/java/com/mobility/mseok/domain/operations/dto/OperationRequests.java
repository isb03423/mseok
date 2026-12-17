
package com.mobility.mseok.domain.operations.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import com.mobility.mseok.domain.vehicle.enums.VehicleType;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public final class OperationRequests {

    private OperationRequests() {
    }

    public enum RecognitionResult {
        SUCCESS,
        LOW_CONFIDENCE,
        FAIL
    }

    public enum GateCommand {
        OPEN,
        HOLD
    }

    public enum EntryResult {
        ENTERED,
        NOT_ENTERED,
        UNKNOWN
    }

    public record PlateEvent(@NotNull @Positive Long facilityId, @NotBlank @Size(max = 30) String cameraCode,
            @NotNull OffsetDateTime detectedAt, @NotNull RecognitionResult recognitionResult,
            @Size(max = 20) String plateNumber, @DecimalMin("0") @DecimalMax("1") BigDecimal confidence,
            @Size(max = 255) String imagePath, @NotBlank @Size(max = 100) String eventKey) {
    }

    public record GateResult(@NotNull GateCommand gateCommand, @NotNull EntryResult entryResult,
            @NotNull OffsetDateTime occurredAt) {
    }

    public record VisitCreate(@NotNull @Positive Long facilityId, @Positive Long recognitionId,
            @NotBlank @Size(max = 20) String plateNumber,
            @Size(max = 50) String driverName, @Size(max = 20) String driverPhone, VehicleType vehicleType,
            @Size(max = 100) String speciesOrCargo, OffsetDateTime disinfectedAt, @Size(max = 100) String routeFrom,
            @Size(max = 100) String routeTo, @Size(max = 255) String disinfectionNote,
            @Size(max = 50) String disinfectionZoneType, @Size(max = 50) String regionName) {
    }

    public record VisitUpdate(@Size(max = 20) String plateNumber, @Size(max = 50) String driverName,
            @Size(max = 20) String driverPhone, @Size(max = 100) String speciesOrCargo,
            @Size(max = 100) String routeFrom, @Size(max = 100) String routeTo,
            @Size(max = 255) String disinfectionNote, @Size(max = 50) String disinfectionZoneType,
            @Size(max = 50) String regionName) {
    }

    public record Completion(@NotNull OffsetDateTime completedAt, @Size(max = 255) String disinfectionNote,
            @Size(max = 100) String routeFrom, @Size(max = 100) String routeTo,
            @Size(max = 100) String idempotencyKey) {
    }

    public record Reprint(@Size(max = 255) String reason) {
    }
}
