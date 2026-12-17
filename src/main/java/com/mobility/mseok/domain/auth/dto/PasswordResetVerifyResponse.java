package com.mobility.mseok.domain.auth.dto;

import java.time.OffsetDateTime;

public record PasswordResetVerifyResponse(
        String resetToken,
        OffsetDateTime expiresAt) {
}
