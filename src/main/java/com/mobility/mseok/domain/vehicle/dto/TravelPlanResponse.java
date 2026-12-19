package com.mobility.mseok.domain.vehicle.dto;

import java.time.OffsetDateTime;

public record TravelPlanResponse(long planId, long vehicleId, String routeFrom, String routeTo,
        OffsetDateTime startedAt, OffsetDateTime endedAt) {
}
