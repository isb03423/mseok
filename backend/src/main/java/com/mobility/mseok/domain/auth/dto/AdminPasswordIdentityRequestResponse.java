package com.mobility.mseok.domain.auth.dto;

import java.time.OffsetDateTime;

public record AdminPasswordIdentityRequestResponse(String authRequestId, OffsetDateTime expiresAt) {
}
