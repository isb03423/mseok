package com.mobility.mseok.domain.auth.dto;

import java.time.OffsetDateTime;

public record SmsVerificationResponse(
        String verificationId,
        OffsetDateTime expiresAt) {
}
