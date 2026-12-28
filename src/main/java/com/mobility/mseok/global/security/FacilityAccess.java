
package com.mobility.mseok.global.security;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import com.mobility.mseok.domain.auth.entity.UserAccount;
import com.mobility.mseok.domain.auth.repository.UserAccountRepository;
import com.mobility.mseok.domain.facility.enums.FacilityType;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class FacilityAccess {

    private final UserAccountRepository accounts;

    public Scope resolve(Jwt jwt) {
        UserAccount account = accounts.findWithFacilityByUserId(JwtTokenProvider.extractUserId(jwt))
                .orElseThrow(() -> new BusinessException(ErrorCode.ACCESS_DENIED));
        if (!account.isActive()
                || !account.getRole().name().equals(jwt.getClaimAsString(JwtTokenProvider.ROLE_CLAIM))) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
        if (account.getRole() == UserRole.CONTROL_ADMIN) {
            return new Scope(account.getUserId(), null);
        }
        FacilityType requiredType = switch (account.getRole()) {
            case HUB_ADMIN -> FacilityType.DISINFECTION_HUB;
            case LIVESTOCK_ADMIN -> FacilityType.LIVESTOCK_FACILITY;
            default -> null;
        };
        if (requiredType != null && account.getFacility() != null
                && account.getFacility().getFacilityType() == requiredType
                && account.getFacility().isActive()) {
            return new Scope(account.getUserId(), account.getFacility().getFacilityId());
        }
        throw new BusinessException(ErrorCode.ACCESS_DENIED);
    }

    public record Scope(long userId, Long facilityId) {
        public Long restrict(Long requestedFacility) {
            if (facilityId != null && requestedFacility != null && !facilityId.equals(requestedFacility)) {
                throw new BusinessException(ErrorCode.ACCESS_DENIED);
            }
            return facilityId == null ? requestedFacility : facilityId;
        }
    }
}
