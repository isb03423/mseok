package com.mobility.mseok.domain.auth.entity;

import java.time.OffsetDateTime;

import com.mobility.mseok.domain.auth.enums.DriverIdentityServiceType;
import com.mobility.mseok.domain.auth.enums.DriverIdentityStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 운전자 본인인증(포트원 V2 · KG이니시스 통합인증) 요청 세션(AUTH-09, AUTH-10).
 */
@Getter
@Entity
@Table(name = "driver_identity_request")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DriverIdentityRequest {

    @Id
    @Column(name = "auth_request_id", length = 36)
    private String authRequestId;

    @Enumerated(EnumType.STRING)
    @Column(name = "service_type", length = 30)
    private DriverIdentityServiceType serviceType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private DriverIdentityStatus status;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "verified_at")
    private OffsetDateTime verifiedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    public DriverIdentityRequest(String authRequestId, DriverIdentityServiceType serviceType, OffsetDateTime expiresAt,
            OffsetDateTime createdAt) {
        this.authRequestId = authRequestId;
        this.serviceType = serviceType;
        this.status = DriverIdentityStatus.PENDING;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    public boolean isExpired(OffsetDateTime now) {
        return !expiresAt.isAfter(now);
    }

    public void markVerified(OffsetDateTime now) {
        this.status = DriverIdentityStatus.VERIFIED;
        this.verifiedAt = now;
    }

    public void markExpired() {
        this.status = DriverIdentityStatus.EXPIRED;
    }
}
