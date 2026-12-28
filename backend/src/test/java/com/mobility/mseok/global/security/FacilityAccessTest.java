package com.mobility.mseok.global.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import com.mobility.mseok.domain.auth.entity.UserAccount;
import com.mobility.mseok.domain.auth.repository.UserAccountRepository;
import com.mobility.mseok.domain.facility.entity.Facility;
import com.mobility.mseok.domain.facility.enums.FacilityType;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

class FacilityAccessTest {

    private final UserAccountRepository accounts = mock(UserAccountRepository.class);
    private final FacilityAccess access = new FacilityAccess(accounts);

    @Test
    void livestockAdminIsScopedToOwnFacility() {
        Jwt jwt = account(UserRole.LIVESTOCK_ADMIN, FacilityType.LIVESTOCK_FACILITY, true);

        assertThat(access.resolve(jwt)).isEqualTo(new FacilityAccess.Scope(1L, 9L));
    }

    @Test
    void livestockAdminOnHubIsDenied() {
        assertDenied(account(UserRole.LIVESTOCK_ADMIN, FacilityType.DISINFECTION_HUB, true));
    }

    @Test
    void inactiveLivestockFacilityIsDenied() {
        assertDenied(account(UserRole.LIVESTOCK_ADMIN, FacilityType.LIVESTOCK_FACILITY, false));
    }

    @Test
    void hubAdminOnLivestockFacilityIsDenied() {
        assertDenied(account(UserRole.HUB_ADMIN, FacilityType.LIVESTOCK_FACILITY, true));
    }

    private void assertDenied(Jwt jwt) {
        assertThatThrownBy(() -> access.resolve(jwt))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.ACCESS_DENIED));
    }

    private Jwt account(UserRole role, FacilityType type, boolean facilityActive) {
        Facility facility = mock(Facility.class);
        when(facility.getFacilityId()).thenReturn(9L);
        when(facility.getFacilityType()).thenReturn(type);
        when(facility.isActive()).thenReturn(facilityActive);
        UserAccount user = mock(UserAccount.class);
        when(user.getUserId()).thenReturn(1L);
        when(user.getRole()).thenReturn(role);
        when(user.isActive()).thenReturn(true);
        when(user.getFacility()).thenReturn(facility);
        when(accounts.findWithFacilityByUserId(1L)).thenReturn(Optional.of(user));
        return new Jwt("token", null, null, Map.of("alg", "HS256"),
                Map.of("sub", "1", JwtTokenProvider.ROLE_CLAIM, role.name()));
    }
}
