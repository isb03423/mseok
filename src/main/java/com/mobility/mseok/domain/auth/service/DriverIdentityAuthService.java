package com.mobility.mseok.domain.auth.service;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.mobility.mseok.domain.auth.dto.DriverIdentityRequestCreate;
import com.mobility.mseok.domain.auth.dto.DriverIdentityRequestResponse;
import com.mobility.mseok.domain.auth.dto.TokenResponse;
import com.mobility.mseok.domain.auth.entity.DriverIdentityRequest;
import com.mobility.mseok.domain.auth.entity.UserAccount;
import com.mobility.mseok.domain.auth.enums.DriverIdentityServiceType;
import com.mobility.mseok.domain.auth.enums.DriverIdentityStatus;
import com.mobility.mseok.domain.auth.repository.DriverIdentityRequestRepository;
import com.mobility.mseok.domain.auth.repository.UserAccountRepository;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.security.UserRole;

/**
 * 운전자 본인인증(포트원 V2 · KG이니시스 통합인증) 요청·확인 및 토큰 발급(AUTH-09, AUTH-10).
 * 포트원 V2 API Secret이 설정되었거나 mock-identity-enabled=false이면 포트원 서버에서 실제 인증 결과를 검증한다.
 * 외부 HTTP 호출 동안 DB 커넥션을 점유하지 않도록(BE-15) 검증 호출을 트랜잭션 밖에서 실행한다.
 */
@Service
public class DriverIdentityAuthService {

    private static final Duration REQUEST_TTL = Duration.ofMinutes(5);
    private static final String DEFAULT_MOCK_DRIVER_NAME = "테스트운전자";
    private static final String DEFAULT_MOCK_DRIVER_PHONE = "01000000000";

    private final DriverIdentityRequestRepository driverIdentityRequestRepository;
    private final UserAccountRepository userAccountRepository;
    private final AuthService authService;
    private final PortOneIdentityClient portOneIdentityClient;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final boolean mockIdentityEnabled;

    public DriverIdentityAuthService(DriverIdentityRequestRepository driverIdentityRequestRepository,
            UserAccountRepository userAccountRepository, AuthService authService,
            PortOneIdentityClient portOneIdentityClient, TransactionTemplate transactionTemplate, Clock clock,
            @Value("${app.auth.mock-identity-enabled:false}") boolean mockIdentityEnabled) {
        this.driverIdentityRequestRepository = driverIdentityRequestRepository;
        this.userAccountRepository = userAccountRepository;
        this.authService = authService;
        this.portOneIdentityClient = portOneIdentityClient;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.mockIdentityEnabled = mockIdentityEnabled;
    }

    @Transactional
    public DriverIdentityRequestResponse createIdentityRequest(DriverIdentityRequestCreate request) {
        if (!mockIdentityEnabled && !portOneIdentityClient.isConfigured()) {
            throw new BusinessException(ErrorCode.EXTERNAL_AUTH_ERROR, "본인인증 연동 설정이 완료되지 않았습니다.");
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        OffsetDateTime expiresAt = now.plus(REQUEST_TTL);
        DriverIdentityServiceType serviceType = request != null ? request.serviceType() : null;

        DriverIdentityRequest identityRequest = driverIdentityRequestRepository
                .save(new DriverIdentityRequest(UUID.randomUUID().toString(), serviceType, expiresAt, now));
        return new DriverIdentityRequestResponse(identityRequest.getAuthRequestId(), identityRequest.getStatus(),
                identityRequest.getExpiresAt());
    }

    public TokenResponse verifyIdentityRequest(String authRequestId) {
        ensurePendingNotExpired(authRequestId);

        PortOneIdentityClient.VerifiedIdentity identity = resolveIdentity(authRequestId);

        TokenResponse response = transactionTemplate
                .execute(status -> completeVerification(authRequestId, identity));
        if (response == null) {
            throw new BusinessException(ErrorCode.IDENTITY_VERIFICATION_EXPIRED);
        }
        return response;
    }

    private void ensurePendingNotExpired(String authRequestId) {
        Boolean expired = transactionTemplate.execute(status -> {
            OffsetDateTime now = OffsetDateTime.now(clock);
            DriverIdentityRequest identityRequest = loadPendingRequestOrThrow(authRequestId);
            if (identityRequest.isExpired(now)) {
                identityRequest.markExpired();
                return true;
            }
            return false;
        });
        if (Boolean.TRUE.equals(expired)) {
            throw new BusinessException(ErrorCode.IDENTITY_VERIFICATION_EXPIRED);
        }
    }

    private PortOneIdentityClient.VerifiedIdentity resolveIdentity(String authRequestId) {
        if (!mockIdentityEnabled || portOneIdentityClient.isConfigured()) {
            return portOneIdentityClient.fetchVerifiedIdentity(authRequestId);
        }
        // 포트원 키가 없는 모의 인증 환경에서는 기본 테스트 운전자 계정을 사용한다.
        return new PortOneIdentityClient.VerifiedIdentity(DEFAULT_MOCK_DRIVER_NAME, DEFAULT_MOCK_DRIVER_PHONE);
    }

    private TokenResponse completeVerification(String authRequestId,
            PortOneIdentityClient.VerifiedIdentity identity) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        DriverIdentityRequest identityRequest = loadPendingRequestOrThrow(authRequestId);
        if (identityRequest.isExpired(now)) {
            identityRequest.markExpired();
            return null;
        }

        UserAccount driver = findOrCreateDriver(identity.driverName(), identity.normalizedPhone());
        if (!driver.isActive()) {
            throw new BusinessException(ErrorCode.ACCOUNT_DISABLED);
        }

        identityRequest.markVerified(now);
        driver.recordLogin(now);
        return authService.issueAndPersistTokens(driver, now);
    }

    private DriverIdentityRequest loadPendingRequestOrThrow(String authRequestId) {
        DriverIdentityRequest identityRequest = driverIdentityRequestRepository.findByAuthRequestId(authRequestId)
                .orElseThrow(() -> new BusinessException(ErrorCode.IDENTITY_VERIFICATION_NOT_FOUND));
        if (identityRequest.getStatus() != DriverIdentityStatus.PENDING) {
            throw new BusinessException(ErrorCode.IDENTITY_VERIFICATION_EXPIRED);
        }
        return identityRequest;
    }

    private UserAccount findOrCreateDriver(String driverName, String normalizedPhone) {
        return userAccountRepository.findByRoleAndPhone(UserRole.DRIVER, normalizedPhone)
                .map(existing -> {
                    existing.updateUserName(driverName);
                    return existing;
                })
                .orElseGet(() -> createDriverSafely(driverName, normalizedPhone));
    }

    private UserAccount createDriverSafely(String driverName, String normalizedPhone) {
        try {
            return userAccountRepository.saveAndFlush(UserAccount.builder()
                    .userName(driverName)
                    .role(UserRole.DRIVER)
                    .phone(normalizedPhone)
                    .active(true)
                    .build());
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS, "동일한 본인인증이 동시에 처리 중입니다. 다시 시도해 주세요.");
        }
    }
}
