package com.mobility.mseok.domain.auth.dto;

import com.mobility.mseok.global.security.UserRole;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AdminUserCreateRequest(
        @NotBlank @Size(max = 50) String loginId,
        @NotBlank @Size(max = 50) String userName,
        @NotBlank @Pattern(regexp = "010[0-9]{8}") String phone,
        @Size(max = 100) String organizationName,
        @NotNull UserRole role,
        Long facilityId,
        @NotBlank @Size(min = 8, max = 64) String password) {
}
