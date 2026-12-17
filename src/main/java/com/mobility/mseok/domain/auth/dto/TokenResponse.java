package com.mobility.mseok.domain.auth.dto;

public record TokenResponse(
        String accessToken,
        String refreshToken,
        long expiresIn) {
}
