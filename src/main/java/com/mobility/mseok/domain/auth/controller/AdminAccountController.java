package com.mobility.mseok.domain.auth.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.auth.dto.AdminHubChoiceResponse;
import com.mobility.mseok.domain.auth.dto.AdminPasswordChangeRequest;
import com.mobility.mseok.domain.auth.dto.AdminProfileUpdateRequest;
import com.mobility.mseok.domain.auth.dto.AdminRoleChangeRequest;
import com.mobility.mseok.domain.auth.dto.AdminUserCreateRequest;
import com.mobility.mseok.domain.auth.dto.AdminUserListResponse;
import com.mobility.mseok.domain.auth.dto.AuthUserResponse;
import com.mobility.mseok.domain.auth.service.AdminAccountService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;
import com.mobility.mseok.global.security.JwtTokenProvider;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "관리자 계정 관리")
@RestController
@RequiredArgsConstructor
public class AdminAccountController {

    private final AdminAccountService accounts;
    private final FacilityAccess facilityAccess;

    @Operation(summary = "관리자 계정 목록 조회")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @GetMapping("/api/admin/users")
    public ApiResponse<AdminUserListResponse> list(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        facilityAccess.resolve(jwt);
        return ApiResponse.success(accounts.list(page, size));
    }

    @Operation(summary = "거점관리자 담당 시설 선택 목록")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @GetMapping("/api/admin/users/hubs")
    public ApiResponse<List<AdminHubChoiceResponse>> hubs(@AuthenticationPrincipal Jwt jwt) {
        facilityAccess.resolve(jwt);
        return ApiResponse.success(accounts.hubs());
    }

    @Operation(summary = "관리자 계정 추가")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @PostMapping("/api/admin/users")
    public ResponseEntity<ApiResponse<AuthUserResponse>> create(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody AdminUserCreateRequest request) {
        facilityAccess.resolve(jwt);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(accounts.create(request)));
    }

    @Operation(summary = "관리자 권한 및 담당 시설 변경")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @PatchMapping("/api/admin/users/{userId}/role")
    public ApiResponse<AuthUserResponse> changeRole(@AuthenticationPrincipal Jwt jwt, @PathVariable long userId,
            @Valid @RequestBody AdminRoleChangeRequest request) {
        long actorId = facilityAccess.resolve(jwt).userId();
        return ApiResponse.success(accounts.changeRole(actorId, userId, request));
    }

    @Operation(summary = "내 계정 이름 및 전화번호 수정")
    @PreAuthorize("hasAnyRole('CONTROL_ADMIN', 'HUB_ADMIN')")
    @PatchMapping("/api/auth/me")
    public ApiResponse<AuthUserResponse> updateProfile(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody AdminProfileUpdateRequest request) {
        return ApiResponse.success(accounts.updateProfile(JwtTokenProvider.extractUserId(jwt),
                jwt.getClaimAsString(JwtTokenProvider.ROLE_CLAIM), request));
    }

    @Operation(summary = "현재 비밀번호 확인 및 비밀번호 변경")
    @PreAuthorize("hasAnyRole('CONTROL_ADMIN', 'HUB_ADMIN')")
    @PostMapping("/api/auth/me/password")
    public ResponseEntity<Void> changePassword(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody AdminPasswordChangeRequest request) {
        accounts.changePassword(JwtTokenProvider.extractUserId(jwt),
                jwt.getClaimAsString(JwtTokenProvider.ROLE_CLAIM), request);
        return ResponseEntity.noContent().build();
    }
}
