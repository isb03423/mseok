package com.mobility.mseok.domain.auth.dto;

public record AdminLoginResponse(
        String accessToken,
        String refreshToken,
        long expiresIn,
        AuthUserResponse user) {
}
