package com.mobility.mseok.domain.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.mobility.mseok.domain.auth.dto.LivestockManagerRequest;
import com.mobility.mseok.domain.auth.dto.LivestockManagerResponse;
import com.mobility.mseok.domain.auth.dto.LivestockManagerUpdateRequest;
import com.mobility.mseok.domain.auth.entity.UserAccount;
import com.mobility.mseok.domain.auth.repository.RefreshTokenRepository;
import com.mobility.mseok.domain.auth.repository.UserAccountRepository;
import com.mobility.mseok.domain.facility.entity.Facility;
import com.mobility.mseok.domain.facility.enums.FacilityType;
import com.mobility.mseok.domain.facility.repository.FacilityRepository;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.security.UserRole;

class LivestockManagerServiceTest {

    private static final String PHONE = "01000009201";

    private final UserAccountRepository accounts = mock(UserAccountRepository.class);
    private final FacilityRepository facilities = mock(FacilityRepository.class);
    private final RefreshTokenRepository refreshTokens = mock(RefreshTokenRepository.class);
    private final LivestockManagerService service = new LivestockManagerService(accounts, facilities, refreshTokens,
            Clock.fixed(Instant.parse("2026-12-23T00:00:00Z"), ZoneOffset.UTC));

    @Test
    void createSavesManagerForActiveLivestockFacility() {
        facility(9L, FacilityType.LIVESTOCK_FACILITY);
        when(accounts.saveAndFlush(any())).thenAnswer(invocation -> {
            UserAccount saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "userId", 5L);
            return saved;
        });

        LivestockManagerResponse created = service.create(new LivestockManagerRequest(" 테스트 관리자 ", PHONE, 9L));

        assertThat(created).isEqualTo(
                new LivestockManagerResponse(5L, "테스트 관리자", PHONE, 9L, "테스트 시설 9", true));
    }

    @Test
    void createRejectsNonLivestockFacility() {
        facility(3L, FacilityType.DISINFECTION_HUB);

        assertRejected(() -> service.create(new LivestockManagerRequest("테스트 관리자", PHONE, 3L)),
                ErrorCode.INVALID_INPUT);
        verify(accounts, never()).saveAndFlush(any());
    }

    @Test
    void duplicatePhoneIsRejected() {
        facility(9L, FacilityType.LIVESTOCK_FACILITY);
        when(accounts.findByRoleAndPhone(UserRole.LIVESTOCK_ADMIN, PHONE))
                .thenReturn(Optional.of(mock(UserAccount.class)));

        assertRejected(() -> service.create(new LivestockManagerRequest("테스트 관리자", PHONE, 9L)),
                ErrorCode.STATE_CONFLICT);
        verify(accounts, never()).saveAndFlush(any());
    }

    @Test
    void deactivationAndFacilityChangeRevokeRefreshTokens() {
        manager(1L, UserRole.LIVESTOCK_ADMIN);
        manager(2L, UserRole.LIVESTOCK_ADMIN);
        facility(10L, FacilityType.LIVESTOCK_FACILITY);

        LivestockManagerResponse deactivated = service.update(1L, new LivestockManagerUpdateRequest(9L, false));
        LivestockManagerResponse moved = service.update(2L, new LivestockManagerUpdateRequest(10L, true));

        assertThat(deactivated.active()).isFalse();
        assertThat(moved.facilityId()).isEqualTo(10L);
        verify(refreshTokens).revokeAllActiveByUserId(eq(1L), any());
        verify(refreshTokens).revokeAllActiveByUserId(eq(2L), any());
    }

    @Test
    void unchangedAssignmentKeepsRefreshTokens() {
        manager(1L, UserRole.LIVESTOCK_ADMIN);
        facility(9L, FacilityType.LIVESTOCK_FACILITY);

        service.update(1L, new LivestockManagerUpdateRequest(9L, true));

        verify(refreshTokens, never()).revokeAllActiveByUserId(any(), any());
    }

    @Test
    void updateCannotTouchOtherRoles() {
        manager(1L, UserRole.CONTROL_ADMIN);

        assertRejected(() -> service.update(1L, new LivestockManagerUpdateRequest(null, false)),
                ErrorCode.USER_NOT_FOUND);
    }

    private static void assertRejected(Runnable action, ErrorCode code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(BusinessException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(code));
    }

    private Facility facility(long id, FacilityType type) {
        Facility facility = mock(Facility.class);
        when(facility.getFacilityId()).thenReturn(id);
        when(facility.getFacilityName()).thenReturn("테스트 시설 " + id);
        when(facility.getFacilityType()).thenReturn(type);
        when(facility.isActive()).thenReturn(true);
        when(facilities.findById(id)).thenReturn(Optional.of(facility));
        return facility;
    }

    private void manager(long userId, UserRole role) {
        UserAccount user = UserAccount.builder().userName("테스트 관리자").role(role).phone(PHONE)
                .facility(facility(9L, FacilityType.LIVESTOCK_FACILITY)).build();
        ReflectionTestUtils.setField(user, "userId", userId);
        when(accounts.findLockedByUserId(userId)).thenReturn(Optional.of(user));
    }
}
