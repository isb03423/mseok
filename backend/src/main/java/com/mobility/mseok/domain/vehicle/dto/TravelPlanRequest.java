package com.mobility.mseok.domain.vehicle.dto;

import jakarta.validation.constraints.NotNull;

public record TravelPlanRequest(
        @NotNull Long originFacilityId,
        @NotNull Long destinationFacilityId) {
}
