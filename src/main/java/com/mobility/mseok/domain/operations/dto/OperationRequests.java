
package com.mobility.mseok.domain.operations.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public final class OperationRequests {

    private static final String DISINFECTION_ZONE = "(?:발생지|위험지역|관리지역|기타)";
    private static final String DISINFECTION_ZONE_PATTERN = DISINFECTION_ZONE + "(?:, " + DISINFECTION_ZONE + ")*|\\s*";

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
            @Size(max = 20) String plateNumber,
            @DecimalMin("0") @DecimalMax("1") BigDecimal detectionConfidence,
            @DecimalMin("0") @DecimalMax("1") BigDecimal ocrConfidence,
            @Size(max = 255) String imagePath, @NotBlank @Size(max = 100) String eventKey) {
    }

    public record GateResult(@NotNull GateCommand gateCommand, @NotNull EntryResult entryResult,
            @NotNull OffsetDateTime occurredAt) {
    }

    public enum ManualDecision {
        APPROVED,
        REJECTED
    }

    public record VisitCreate(@Positive Long facilityId, @Positive Long recognitionId,
            @NotBlank @Size(max = 20) String plateNumber) {
    }

    public record PlateCorrection(@NotBlank @Size(max = 20) String plateNumber) {
    }

    public record EntryDecision(@NotNull ManualDecision decision,
            @Size(max = 255) String visitPurpose, @NotBlank @Size(max = 255) String reason) {
    }

    public record ArrivalDecision(@NotNull ManualDecision decision, @Size(max = 255) String reason) {
    }

    public record Completion(@NotNull OffsetDateTime completedAt,
            @Size(max = 20) String plateNumber,
            @Size(max = 50) String driverName,
            @Size(max = 20) String driverPhone,
            @Size(max = 100) String vehicleType,
            @Size(max = 100) String routeFrom,
            @Positive Long destinationFacilityId,
            @Size(max = 255) String disinfectionNote,
            @Size(max = 50) @Pattern(regexp = DISINFECTION_ZONE_PATTERN) String disinfectionZoneType,
            @Size(max = 50) String regionName,
            @Size(max = 100) String idempotencyKey) {
    }

    public record Reprint(@Size(max = 255) String reason) {
    }
}
