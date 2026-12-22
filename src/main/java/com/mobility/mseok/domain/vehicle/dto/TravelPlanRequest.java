package com.mobility.mseok.domain.vehicle.dto;

import jakarta.validation.constraints.Size;

public record TravelPlanRequest(
        @Size(max = 100) String routeFrom,
        @Size(max = 100) String routeTo) {
}
