package com.mobility.mseok.domain.auth.dto;

public record LivestockManagerResponse(
        long userId,
        String userName,
        String phone,
        long facilityId,
        String facilityName,
        boolean active) {
}
