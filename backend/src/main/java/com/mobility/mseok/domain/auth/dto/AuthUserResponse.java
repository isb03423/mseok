package com.mobility.mseok.domain.auth.dto;

import com.mobility.mseok.global.security.UserRole;

public record AuthUserResponse(
        Long userId,
        String loginId,
        String userName,
        UserRole role,
        Long facilityId,
        String facilityName,
        String organizationName,
        String phone) {
}
