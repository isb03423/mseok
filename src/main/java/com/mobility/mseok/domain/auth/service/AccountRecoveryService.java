package com.mobility.mseok.domain.auth.service;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.mobility.mseok.domain.auth.dto.AdminPasswordIdentityRequestCreate;
import com.mobility.mseok.domain.auth.dto.AdminPasswordIdentityRequestResponse;
import com.mobility.mseok.domain.auth.dto.AdminPasswordIdentityVerifyRequest;
import com.mobility.mseok.domain.auth.dto.PasswordResetConfirmRequest;
import com.mobility.mseok.domain.auth.dto.PasswordResetVerifyResponse;
import com.mobility.mseok.domain.auth.entity.AdminPasswordIdentityRequest;
import com.mobility.mseok.domain.auth.entity.PasswordResetToken;
import com.mobility.mseok.domain.auth.entity.UserAccount;
import com.mobility.mseok.domain.auth.repository.AdminPasswordIdentityRequestRepository;
import com.mobility.mseok.domain.auth.repository.PasswordResetTokenRepository;
import com.mobility.mseok.domain.auth.repository.RefreshTokenRepository;
import com.mobility.mseok.domain.auth.repository.UserAccountRepository;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

import lombok.RequiredArgsConstructor;

/**
 * 관리자 본인인증 및 비밀번호 재설정.
 */
@Service
@RequiredArgsConstructor
public class AccountRecoveryService {

    private static final Duration IDENTITY_REQUEST_TTL = Duration.ofMinutes(5);
    private static final Duration RESET_TOKEN_TTL = Duration.ofMinutes(10);

    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final UserAccountRepository userAccountRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final AdminPasswordIdentityRequestRepository adminPasswordIdentityRequestRepository;
    private final PortOneIdentityClient portOneIdentityClient;
    private final TransactionTemplate transactionTemplate;

    @Transactional
    public AdminPasswordIdentityRequestResponse createPasswordIdentityRequest(
            AdminPasswordIdentityRequestCreate request) {
        if (!portOneIdentityClient.isConfigured()) {
            throw new BusinessException(ErrorCode.EXTERNAL_AUTH_ERROR, "본인인증 연동 설정이 완료되지 않았습니다.");
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        OffsetDateTime expiresAt = now.plus(IDENTITY_REQUEST_TTL);
        String authRequestId = UUID.randomUUID().toString();
        // 계정 존재 여부는 본인인증을 완료하기 전에는 공개하지 않는다.
        adminPasswordIdentityRequestRepository.save(
                new AdminPasswordIdentityRequest(authRequestId, request.loginId().trim(), expiresAt, now));
        return new AdminPasswordIdentityRequestResponse(authRequestId, expiresAt);
    }

    public PasswordResetVerifyResponse verifyPasswordIdentity(AdminPasswordIdentityVerifyRequest request) {
        String authRequestId = request.authRequestId();
        AdminPasswordIdentityRequest pending = adminPasswordIdentityRequestRepository.findById(authRequestId)
                .orElseThrow(() -> new BusinessException(ErrorCode.IDENTITY_VERIFICATION_NOT_FOUND));
        if (!pending.isUsable(OffsetDateTime.now(clock))) {
            throw new BusinessException(ErrorCode.IDENTITY_VERIFICATION_EXPIRED);
        }

        // 외부 조회 중에는 DB 트랜잭션을 점유하지 않는다.
        PortOneIdentityClient.VerifiedIdentity identity = portOneIdentityClient.fetchVerifiedIdentity(authRequestId);
        PasswordResetVerifyResponse response = transactionTemplate.execute(status -> {
            OffsetDateTime now = OffsetDateTime.now(clock);
            AdminPasswordIdentityRequest identityRequest = adminPasswordIdentityRequestRepository
                    .findByAuthRequestId(authRequestId)
                    .filter(challenge -> challenge.isUsable(now))
                    .orElseThrow(() -> new BusinessException(ErrorCode.IDENTITY_VERIFICATION_EXPIRED));

            // 인증 결과는 원래 요청의 아이디에만 사용하고, 일치 여부와 관계없이 한 번만 소비한다.
            identityRequest.markUsed(now);
            return userAccountRepository.findLockedByLoginId(identityRequest.getLoginId())
                    .filter(user -> user.isActive() && user.isAdmin() && matchesIdentity(user, identity))
                    .map(user -> issueResetToken(user.getUserId(), now))
                    .orElse(null);
        });
        if (response == null) {
            throw new BusinessException(ErrorCode.IDENTITY_VERIFICATION_FAILED, "등록된 계정 정보와 본인인증 결과가 일치하지 않습니다.");
        }
        return response;
    }

    private boolean matchesIdentity(UserAccount user, PortOneIdentityClient.VerifiedIdentity identity) {
        if (user.getUserName() == null || !user.getUserName().trim().equals(identity.driverName())) {
            return false;
        }
        try {
            return AuthCryptoSupport.normalizePhone(user.getPhone()).equals(identity.normalizedPhone());
        } catch (BusinessException exception) {
            return false;
        }
    }

    private PasswordResetVerifyResponse issueResetToken(Long userId, OffsetDateTime now) {
        String resetToken = AuthCryptoSupport.generateOpaqueToken();
        OffsetDateTime expiresAt = now.plus(RESET_TOKEN_TTL);
        passwordResetTokenRepository.save(new PasswordResetToken(userId,
                AuthCryptoSupport.sha256Hex(resetToken), expiresAt, now));

        return new PasswordResetVerifyResponse(resetToken, expiresAt);
    }

    @Transactional
    public void confirmPasswordReset(PasswordResetConfirmRequest request) {
        if (!request.newPassword().equals(request.newPasswordConfirm())) {
            throw new BusinessException(ErrorCode.PASSWORD_MISMATCH);
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        String tokenHash = AuthCryptoSupport.sha256Hex(request.resetToken());
        PasswordResetToken resetToken = passwordResetTokenRepository.findByTokenHash(tokenHash)
                .filter(token -> token.isUsable(now))
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_RESET_TOKEN));

        UserAccount user = userAccountRepository.findLockedByUserId(resetToken.getUserId())
                .filter(account -> account.isAdmin() && account.isActive())
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_RESET_TOKEN));

        AuthCryptoSupport.validatePasswordBytes(request.newPassword());
        user.changePasswordHash(passwordEncoder.encode(request.newPassword()));
        resetToken.markUsed(now);
        // 비밀번호 변경 후 기존 로그인 세션을 모두 무효화한다.
        refreshTokenRepository.revokeAllActiveByUserId(user.getUserId(), now);
    }
}
