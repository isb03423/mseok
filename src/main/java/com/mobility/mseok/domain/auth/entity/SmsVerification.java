package com.mobility.mseok.domain.auth.entity;

import java.time.OffsetDateTime;

import com.mobility.mseok.domain.auth.enums.SmsVerificationPurpose;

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
 * 관리자 아이디 찾기·비밀번호 재설정용 6자리 휴대폰 인증 요청(AUTH-05~07).
 */
@Getter
@Entity
@Table(name = "sms_verification")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SmsVerification {

    @Id
    @Column(name = "verification_id", length = 36)
    private String verificationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false, length = 30)
    private SmsVerificationPurpose purpose;

    @Column(name = "phone", nullable = false, length = 20)
    private String phone;

    @Column(name = "code_hash", nullable = false, length = 64)
    private String codeHash;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "verified_at")
    private OffsetDateTime verifiedAt;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    public SmsVerification(String verificationId, SmsVerificationPurpose purpose, String phone, String codeHash,
            OffsetDateTime expiresAt, OffsetDateTime createdAt) {
        this.verificationId = verificationId;
        this.purpose = purpose;
        this.phone = phone;
        this.codeHash = codeHash;
        this.expiresAt = expiresAt;
        this.attemptCount = 0;
        this.createdAt = createdAt;
    }

    public boolean isExpired(OffsetDateTime now) {
        return !expiresAt.isAfter(now);
    }

    public boolean isVerified() {
        return verifiedAt != null;
    }

    public void incrementAttempts() {
        this.attemptCount++;
    }

    public void markVerified(OffsetDateTime now) {
        this.verifiedAt = now;
    }
}
