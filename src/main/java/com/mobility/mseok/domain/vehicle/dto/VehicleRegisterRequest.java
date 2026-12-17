package com.mobility.mseok.domain.vehicle.dto;

import com.mobility.mseok.domain.vehicle.enums.VehicleType;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * API-02 본인 차량 등록 요청.
 */
public record VehicleRegisterRequest(
        @Schema(example = "12가 3456") @NotBlank @Size(max = 20) String plateNumber,
        @Schema(example = "VT01") @NotNull VehicleType vehicleType,
        @Schema(description = "소속 농장 시설 ID(VT19 선택)") @Positive Long homeFacilityId,
        @Schema(description = "비고") @Size(max = 255) String memo,
        OwnershipType ownershipType,
        @Size(max = 100) String companyName,
        Boolean privacyConsent) {

    public VehicleRegisterRequest(String plateNumber, VehicleType vehicleType, Long homeFacilityId, String memo) {
        this(plateNumber, vehicleType, homeFacilityId, memo, null, null, null);
    }

    public enum OwnershipType {
        SELF,
        COMPANY_OR_OTHER
    }
}
