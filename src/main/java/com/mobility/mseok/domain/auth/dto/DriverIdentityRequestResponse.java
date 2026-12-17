package com.mobility.mseok.domain.auth.dto;

import java.time.OffsetDateTime;

import com.mobility.mseok.domain.auth.enums.DriverIdentityStatus;

public record DriverIdentityRequestResponse(
        String authRequestId,
        DriverIdentityStatus status,
        OffsetDateTime expiresAt) {
}
