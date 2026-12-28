package com.mobility.mseok.domain.vehicle.dto;

import java.util.List;

public record TravelFacilitiesResponse(List<Choice> origins, List<Choice> destinations) {

    public record Choice(long facilityId, String facilityName, String region) {
    }
}
