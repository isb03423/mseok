package com.mobility.mseok.domain.vehicle.dto;

import java.time.OffsetDateTime;

import com.mobility.mseok.domain.vehicle.enums.VehicleStatus;
import com.mobility.mseok.domain.vehicle.enums.VehicleType;

/**
 * 차량 등록 정보 응답.
 */
public record VehicleResponse(
        Long vehicleId,
        String plateNumber,
        VehicleType vehicleType,
        String registrationNo,
        Long homeFacilityId,
        VehicleStatus status,
        OffsetDateTime registeredAt,
        String memo) {
}
