package com.mobility.mseok.domain.auth.service;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.mobility.mseok.domain.auth.dto.DriverIdentityRequestResponse;
import com.mobility.mseok.domain.auth.dto.TokenResponse;
import com.mobility.mseok.domain.auth.entity.LivestockIdentityRequest;
import com.mobility.mseok.domain.auth.entity.UserAccount;
import com.mobility.mseok.domain.auth.enums.DriverIdentityStatus;
import com.mobility.mseok.domain.auth.repository.LivestockIdentityRequestRepository;
import com.mobility.mseok.domain.auth.repository.UserAccountRepository;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.security.UserRole;

/**
 * 축산관계시설 관리자 본인인증 요청·확인 및 토큰 발급.
 * 통합관리자가 사전 등록한 휴대전화 번호만 로그인할 수 있으며 계정을 자동으로 만들지 않는다.
 * 외부 HTTP 호출 동안 DB 커넥션을 점유하지 않도록(BE-15) 검증 호출을 트랜잭션 밖에서 실행한다.
 */
@Service
public class LivestockIdentityAuthService {

    private static final Duration REQUEST_TTL = Duration.ofMinutes(5);
    private static final String MOCK_MANAGER_NAME = "테스트축산관리자";
    private static final String MOCK_MANAGER_PHONE = "01000009201";

    private final LivestockIdentityRequestRepository identityRequests;
    private final UserAccountRepository accounts;
    private final AuthService authService;
    private final PortOneIdentityClient portOneIdentityClient;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final boolean mockIdentityEnabled;

    public LivestockIdentityAuthService(LivestockIdentityRequestRepository identityRequests,
            UserAccountRepository accounts, AuthService authService, PortOneIdentityClient portOneIdentityClient,
            TransactionTemplate transactionTemplate, Clock clock,
            @Value("${app.auth.mock-identity-enabled:false}") boolean mockIdentityEnabled) {
        this.identityRequests = identityRequests;
        this.accounts = accounts;
        this.authService = authService;
        this.portOneIdentityClient = portOneIdentityClient;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.mockIdentityEnabled = mockIdentityEnabled;
    }

    @Transactional
    public DriverIdentityRequestResponse createIdentityRequest() {
        if (!mockIdentityEnabled && !portOneIdentityClient.isConfigured()) {
            throw new BusinessException(ErrorCode.EXTERNAL_AUTH_ERROR, "본인인증 연동 설정이 완료되지 않았습니다.");
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        LivestockIdentityRequest request = identityRequests.save(
                new LivestockIdentityRequest(UUID.randomUUID().toString(), now.plus(REQUEST_TTL), now));
        return new DriverIdentityRequestResponse(request.getAuthRequestId(), request.getStatus(),
                request.getExpiresAt());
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
            LivestockIdentityRequest request = loadPendingRequestOrThrow(authRequestId);
            if (request.isExpired(OffsetDateTime.now(clock))) {
                request.markExpired();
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
        return new PortOneIdentityClient.VerifiedIdentity(MOCK_MANAGER_NAME, MOCK_MANAGER_PHONE);
    }

    private TokenResponse completeVerification(String authRequestId,
            PortOneIdentityClient.VerifiedIdentity identity) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        LivestockIdentityRequest request = loadPendingRequestOrThrow(authRequestId);
        if (request.isExpired(now)) {
            request.markExpired();
            return null;
        }

        UserAccount manager = accounts.findLockedByRoleAndPhone(UserRole.LIVESTOCK_ADMIN, identity.normalizedPhone())
                .orElseThrow(() -> new BusinessException(ErrorCode.ACCESS_DENIED,
                        "등록된 축산관계시설 관리자가 아닙니다. 통합관리자에게 등록을 요청해 주세요."));
        if (!manager.isActive()) {
            throw new BusinessException(ErrorCode.ACCOUNT_DISABLED);
        }

        request.markVerified(now);
        // 운전자 흐름과 같이 본인인증으로 확인한 성명을 계정에 반영한다.
        manager.updateUserName(identity.driverName());
        manager.recordLogin(now);
        return authService.issueAndPersistTokens(manager, now);
    }

    private LivestockIdentityRequest loadPendingRequestOrThrow(String authRequestId) {
        LivestockIdentityRequest request = identityRequests.findByAuthRequestId(authRequestId)
                .orElseThrow(() -> new BusinessException(ErrorCode.IDENTITY_VERIFICATION_NOT_FOUND));
        if (request.getStatus() != DriverIdentityStatus.PENDING) {
            throw new BusinessException(ErrorCode.IDENTITY_VERIFICATION_EXPIRED);
        }
        return request;
    }
}
