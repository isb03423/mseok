package com.mobility.mseok.domain.auth.dto;

public record DriverIdentityVerifyResponse(
        String accessToken,
        String refreshToken,
        long expiresIn,
        DriverProfile driver) {

    public record DriverProfile(
            Long userId,
            String driverName,
            String maskedPhone) {
    }
}
