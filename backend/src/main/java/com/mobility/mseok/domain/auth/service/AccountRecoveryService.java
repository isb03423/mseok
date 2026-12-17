package com.mobility.mseok.domain.auth.service;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.auth.dto.AdminFindIdRequest;
import com.mobility.mseok.domain.auth.dto.AdminFindIdResponse;
import com.mobility.mseok.domain.auth.dto.PasswordResetConfirmRequest;
import com.mobility.mseok.domain.auth.dto.PasswordResetVerifyRequest;
import com.mobility.mseok.domain.auth.dto.PasswordResetVerifyResponse;
import com.mobility.mseok.domain.auth.dto.SmsVerificationRequest;
import com.mobility.mseok.domain.auth.dto.SmsVerificationResponse;
import com.mobility.mseok.domain.auth.entity.PasswordResetToken;
import com.mobility.mseok.domain.auth.entity.SmsVerification;
import com.mobility.mseok.domain.auth.entity.UserAccount;
import com.mobility.mseok.domain.auth.enums.SmsVerificationPurpose;
import com.mobility.mseok.domain.auth.repository.PasswordResetTokenRepository;
import com.mobility.mseok.domain.auth.repository.RefreshTokenRepository;
import com.mobility.mseok.domain.auth.repository.SmsVerificationRepository;
import com.mobility.mseok.domain.auth.repository.UserAccountRepository;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.security.UserRole;

import lombok.RequiredArgsConstructor;

/**
 * 관리자 휴대폰 인증·아이디 찾기·비밀번호 재설정(AUTH-05 ~ AUTH-08).
 */
@Service
@RequiredArgsConstructor
public class AccountRecoveryService {

    private static final Duration SMS_CODE_TTL = Duration.ofMinutes(5);
    private static final Duration SMS_COOLDOWN = Duration.ofSeconds(60);
    private static final Duration SMS_WINDOW = Duration.ofMinutes(10);
    private static final long MAX_SMS_PER_WINDOW = 5L;
    private static final int MAX_VERIFY_ATTEMPTS = 5;
    private static final Duration RESET_TOKEN_TTL = Duration.ofMinutes(10);

    private final SmsVerificationRepository smsVerificationRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final UserAccountRepository userAccountRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final SmsCodeSender smsCodeSender;
    private final Clock clock;

    @Transactional
    public SmsVerificationResponse sendSmsVerification(SmsVerificationRequest request) {
        String normalizedPhone = AuthCryptoSupport.normalizePhone(request.phone());
        OffsetDateTime now = OffsetDateTime.now(clock);

        smsVerificationRepository.findTopByPhoneOrderByCreatedAtDesc(normalizedPhone)
                .filter(latest -> latest.getCreatedAt().plus(SMS_COOLDOWN).isAfter(now))
                .ifPresent(latest -> {
                    throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS);
                });

        if (smsVerificationRepository.countByPhoneAndCreatedAtAfter(normalizedPhone,
                now.minus(SMS_WINDOW)) >= MAX_SMS_PER_WINDOW) {
            throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS);
        }

        String verificationId = UUID.randomUUID().toString();
        String code = AuthCryptoSupport.generateSixDigitCode();
        OffsetDateTime expiresAt = now.plus(SMS_CODE_TTL);

        smsVerificationRepository.save(new SmsVerification(verificationId, request.purpose(), normalizedPhone,
                AuthCryptoSupport.sha256Hex(code), expiresAt, now));
        smsCodeSender.send(normalizedPhone, request.purpose(), code);

        return new SmsVerificationResponse(verificationId, expiresAt);
    }

    /**
     * 인증번호 불일치 시 증가시킨 실패 횟수가 롤백되지 않도록 BusinessException은 커밋한다.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public AdminFindIdResponse findAdminId(AdminFindIdRequest request) {
        validateAdminRole(request.role());
        String normalizedPhone = AuthCryptoSupport.normalizePhone(request.phone());
        OffsetDateTime now = OffsetDateTime.now(clock);

        SmsVerification verification = verifySmsCode(request.verificationId(), SmsVerificationPurpose.FIND_ID,
                normalizedPhone, request.verificationCode(), now);

        UserAccount matched = findMatchingAdmin(request.role(), request.organizationName(), request.userName(),
                normalizedPhone, null);
        verification.markVerified(now);

        return new AdminFindIdResponse(AuthCryptoSupport.maskLoginId(matched.getLoginId()));
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public PasswordResetVerifyResponse verifyPasswordReset(PasswordResetVerifyRequest request) {
        validateAdminRole(request.role());
        String normalizedPhone = AuthCryptoSupport.normalizePhone(request.phone());
        OffsetDateTime now = OffsetDateTime.now(clock);

        SmsVerification verification = verifySmsCode(request.verificationId(), SmsVerificationPurpose.RESET_PASSWORD,
                normalizedPhone, request.verificationCode(), now);

        UserAccount matched = findMatchingAdmin(request.role(), request.organizationName(), request.userName(),
                normalizedPhone, request.loginId().trim());
        verification.markVerified(now);

        String resetToken = AuthCryptoSupport.generateOpaqueToken();
        OffsetDateTime expiresAt = now.plus(RESET_TOKEN_TTL);
        passwordResetTokenRepository.save(new PasswordResetToken(matched.getUserId(),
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

        UserAccount user = userAccountRepository.findById(resetToken.getUserId())
                .filter(account -> account.isAdmin() && account.isActive())
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_RESET_TOKEN));

        user.changePasswordHash(passwordEncoder.encode(request.newPassword()));
        resetToken.markUsed(now);
        // 비밀번호 변경 후 기존 로그인 세션을 모두 무효화한다.
        refreshTokenRepository.revokeAllActiveByUserId(user.getUserId(), now);
    }

    private void validateAdminRole(UserRole role) {
        if (role != UserRole.HUB_ADMIN && role != UserRole.CONTROL_ADMIN) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "관리자 유형은 거점 관리자 또는 정부 관리자만 선택할 수 있습니다.");
        }
    }

    private SmsVerification verifySmsCode(String verificationId, SmsVerificationPurpose expectedPurpose,
            String normalizedPhone, String code, OffsetDateTime now) {
        SmsVerification verification = smsVerificationRepository.findById(verificationId)
                .orElseThrow(() -> new BusinessException(ErrorCode.SMS_VERIFICATION_NOT_FOUND));

        if (verification.getPurpose() != expectedPurpose || !verification.getPhone().equals(normalizedPhone)) {
            throw new BusinessException(ErrorCode.SMS_VERIFICATION_NOT_FOUND);
        }
        if (verification.isVerified() || verification.isExpired(now)) {
            throw new BusinessException(ErrorCode.SMS_VERIFICATION_EXPIRED);
        }
        if (verification.getAttemptCount() >= MAX_VERIFY_ATTEMPTS) {
            throw new BusinessException(ErrorCode.SMS_VERIFICATION_ATTEMPTS_EXCEEDED);
        }
        if (!verification.getCodeHash().equals(AuthCryptoSupport.sha256Hex(code))) {
            verification.incrementAttempts();
            if (verification.getAttemptCount() >= MAX_VERIFY_ATTEMPTS) {
                throw new BusinessException(ErrorCode.SMS_VERIFICATION_ATTEMPTS_EXCEEDED);
            }
            throw new BusinessException(ErrorCode.SMS_VERIFICATION_MISMATCH);
        }
        return verification;
    }

    private UserAccount findMatchingAdmin(UserRole role, String organizationName, String userName,
            String normalizedPhone, String expectedLoginId) {
        String targetOrg = organizationName.trim();
        String targetName = userName.trim();

        return userAccountRepository.findActiveAdminsByIdentity(role, targetName, normalizedPhone).stream()
                .filter(user -> matchesOrganization(user, targetOrg))
                .filter(user -> expectedLoginId == null || expectedLoginId.equals(user.getLoginId()))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    }

    private boolean matchesOrganization(UserAccount user, String targetOrg) {
        if (user.getOrganizationName() != null && targetOrg.equals(user.getOrganizationName().trim())) {
            return true;
        }
        return user.getFacility() != null && targetOrg.equals(user.getFacility().getFacilityName().trim());
    }
}
