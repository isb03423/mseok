package com.mobility.mseok.domain.vehicle.dto;

import java.time.OffsetDateTime;

public record TravelPlanResponse(Long planId, long vehicleId, String routeFrom, String routeTo,
        OffsetDateTime startedAt, OffsetDateTime endedAt, String status,
        Long departureEntryId, Long arrivalEntryId, Long destinationFacilityId, boolean canSelectDestination,
        boolean startedWithoutRoute) {
}
