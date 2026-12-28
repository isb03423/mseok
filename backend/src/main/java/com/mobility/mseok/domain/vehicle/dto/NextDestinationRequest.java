package com.mobility.mseok.domain.vehicle.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record NextDestinationRequest(@NotNull @Positive Long destinationFacilityId) {
}
