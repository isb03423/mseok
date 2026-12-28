package com.mobility.mseok.domain.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import org.assertj.core.api.ThrowableAssertAlternative;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.mobility.mseok.domain.auth.dto.TokenResponse;
import com.mobility.mseok.domain.auth.entity.LivestockIdentityRequest;
import com.mobility.mseok.domain.auth.entity.UserAccount;
import com.mobility.mseok.domain.auth.enums.DriverIdentityStatus;
import com.mobility.mseok.domain.auth.repository.LivestockIdentityRequestRepository;
import com.mobility.mseok.domain.auth.repository.UserAccountRepository;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.security.UserRole;

class LivestockIdentityAuthServiceTest {

    private static final String REQUEST_ID = "request-1";
    private static final String PHONE = "01000009201";

    private final Clock clock = Clock.fixed(Instant.parse("2026-12-23T00:00:00Z"), ZoneOffset.UTC);
    private final OffsetDateTime now = OffsetDateTime.now(clock);
    private final LivestockIdentityRequestRepository requests = mock(LivestockIdentityRequestRepository.class);
    private final UserAccountRepository accounts = mock(UserAccountRepository.class);
    private final AuthService authService = mock(AuthService.class);
    private final LivestockIdentityAuthService service = new LivestockIdentityAuthService(requests, accounts,
            authService, mock(PortOneIdentityClient.class),
            new TransactionTemplate(mock(PlatformTransactionManager.class)), clock, true);

    private LivestockIdentityRequest request;

    @BeforeEach
    void setUp() {
        request = pending(now.plusMinutes(5));
    }

    @Test
    void unregisteredPhoneIsRejectedWithoutCreatingAccount() {
        when(accounts.findLockedByRoleAndPhone(UserRole.LIVESTOCK_ADMIN, PHONE)).thenReturn(Optional.empty());

        assertRejected(ErrorCode.ACCESS_DENIED)
                .withMessage("등록된 축산관계시설 관리자가 아닙니다. 통합관리자에게 등록을 요청해 주세요.");
        verify(accounts, never()).save(any());
        verify(accounts, never()).saveAndFlush(any());
        verifyNoInteractions(authService);
    }

    @Test
    void disabledManagerIsRejected() {
        register(false);

        assertRejected(ErrorCode.ACCOUNT_DISABLED);
        verifyNoInteractions(authService);
    }

    @Test
    void registeredPhoneReceivesTokens() {
        UserAccount manager = register(true);
        TokenResponse tokens = new TokenResponse("access", "refresh", 3600);
        when(authService.issueAndPersistTokens(manager, now)).thenReturn(tokens);

        assertThat(service.verifyIdentityRequest(REQUEST_ID)).isEqualTo(tokens);
        assertThat(request.getStatus()).isEqualTo(DriverIdentityStatus.VERIFIED);
        assertThat(manager.getUserName()).isEqualTo("테스트축산관리자");
    }

    @Test
    void expiredRequestIsRejected() {
        request = pending(now);

        assertRejected(ErrorCode.IDENTITY_VERIFICATION_EXPIRED);
        assertThat(request.getStatus()).isEqualTo(DriverIdentityStatus.EXPIRED);
        verifyNoInteractions(authService);
    }

    @Test
    void verifiedRequestCannotBeReused() {
        register(true);
        request.markVerified(now);

        assertRejected(ErrorCode.IDENTITY_VERIFICATION_EXPIRED);
        verifyNoInteractions(authService);
    }

    private ThrowableAssertAlternative<BusinessException> assertRejected(ErrorCode code) {
        var thrown = assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> service.verifyIdentityRequest(REQUEST_ID));
        thrown.satisfies(exception -> assertThat(exception.getErrorCode()).isEqualTo(code));
        return thrown;
    }

    private LivestockIdentityRequest pending(OffsetDateTime expiresAt) {
        LivestockIdentityRequest pending = new LivestockIdentityRequest(REQUEST_ID, expiresAt, now.minusMinutes(1));
        when(requests.findByAuthRequestId(REQUEST_ID)).thenReturn(Optional.of(pending));
        return pending;
    }

    private UserAccount register(boolean active) {
        UserAccount manager = UserAccount.builder().userName("테스트 관리자").role(UserRole.LIVESTOCK_ADMIN).phone(PHONE)
                .active(active).build();
        when(accounts.findLockedByRoleAndPhone(UserRole.LIVESTOCK_ADMIN, PHONE)).thenReturn(Optional.of(manager));
        return manager;
    }
}
