package com.mobility.mseok.domain.vehicle.dto;

import java.util.List;

/**
 * API-01 본인 차량 등록 여부 및 목록 응답. 다른 운전자의 차량은 포함되지 않는다.
 */
public record MyVehiclesResponse(boolean registered, List<VehicleResponse> vehicles) {
}
