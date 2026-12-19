package com.mobility.mseok.domain.vehicle.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record TravelPlanRequest(
        @NotBlank @Size(max = 100) String routeFrom,
        @NotBlank @Size(max = 100) String routeTo) {
}
