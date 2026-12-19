package com.mobility.mseok.domain.auth.dto;

import com.mobility.mseok.global.security.UserRole;

import jakarta.validation.constraints.NotNull;

public record AdminRoleChangeRequest(@NotNull UserRole role, Long facilityId) {
}
