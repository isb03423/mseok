package com.mobility.mseok.domain.auth.entity;

import java.time.OffsetDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "admin_password_identity_request")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AdminPasswordIdentityRequest {

    @Id
    @Column(name = "auth_request_id", length = 36)
    private String authRequestId;

    @Column(name = "login_id", nullable = false, length = 50)
    private String loginId;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "used_at")
    private OffsetDateTime usedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    public AdminPasswordIdentityRequest(String authRequestId, String loginId, OffsetDateTime expiresAt,
            OffsetDateTime createdAt) {
        this.authRequestId = authRequestId;
        this.loginId = loginId;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    public boolean isUsable(OffsetDateTime now) {
        return usedAt == null && expiresAt.isAfter(now);
    }

    public void markUsed(OffsetDateTime now) {
        this.usedAt = now;
    }
}
