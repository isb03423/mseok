package com.mobility.mseok.domain.auth.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.auth.dto.AdminPasswordIdentityRequestCreate;
import com.mobility.mseok.domain.auth.dto.AdminPasswordIdentityRequestResponse;
import com.mobility.mseok.domain.auth.dto.AdminPasswordIdentityVerifyRequest;
import com.mobility.mseok.domain.auth.dto.AuthUserResponse;
import com.mobility.mseok.domain.auth.dto.DriverIdentityRequestCreate;
import com.mobility.mseok.domain.auth.dto.DriverIdentityRequestResponse;
import com.mobility.mseok.domain.auth.dto.PasswordResetConfirmRequest;
import com.mobility.mseok.domain.auth.dto.PasswordResetVerifyResponse;
import com.mobility.mseok.domain.auth.service.AccountRecoveryService;
import com.mobility.mseok.domain.auth.service.AuthService;
import com.mobility.mseok.domain.auth.service.DriverIdentityAuthService;
import com.mobility.mseok.domain.auth.service.LivestockIdentityAuthService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.JwtTokenProvider;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "인증 및 계정", description = "인증 및 계정 관리(AUTH-01 ~ AUTH-10)")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final AccountRecoveryService accountRecoveryService;
    private final DriverIdentityAuthService driverIdentityAuthService;
    private final LivestockIdentityAuthService livestockIdentityAuthService;

    @Operation(summary = "현재 로그인 사용자 정보 조회(AUTH-04)")
    @GetMapping("/me")
    public ApiResponse<AuthUserResponse> getCurrentUser(@AuthenticationPrincipal Jwt jwt) {
        Long userId = JwtTokenProvider.extractUserId(jwt);
        return ApiResponse.success(authService.getCurrentUser(userId));
    }

    @Operation(summary = "관리자 비밀번호 재설정 본인인증 요청", description = "포트원 V2 · KG이니시스 통합인증을 사용합니다.")
    @PostMapping("/admin/password-reset/identity/requests")
    public ResponseEntity<ApiResponse<AdminPasswordIdentityRequestResponse>> createPasswordIdentityRequest(
            @Valid @RequestBody AdminPasswordIdentityRequestCreate request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(accountRecoveryService.createPasswordIdentityRequest(request)));
    }

    @Operation(summary = "관리자 비밀번호 재설정 본인인증 확인", description = "포트원 인증 결과와 계정 정보를 대조해 재설정 토큰을 발급합니다.")
    @PostMapping("/admin/password-reset/identity/verify")
    public ApiResponse<PasswordResetVerifyResponse> verifyPasswordIdentity(
            @Valid @RequestBody AdminPasswordIdentityVerifyRequest request) {
        return ApiResponse.success(accountRecoveryService.verifyPasswordIdentity(request));
    }

    @Operation(summary = "관리자 비밀번호 재설정 완료(AUTH-08)")
    @PostMapping("/admin/password-reset/confirm")
    public ResponseEntity<Void> confirmPasswordReset(@Valid @RequestBody PasswordResetConfirmRequest request) {
        accountRecoveryService.confirmPasswordReset(request);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "운전자 본인인증 요청(AUTH-09)", description = "포트원 V2 · KG이니시스 통합인증을 사용합니다(카카오·네이버·토스·PASS 등).")
    @PostMapping("/driver/identity/requests")
    public ResponseEntity<ApiResponse<DriverIdentityRequestResponse>> createDriverIdentityRequest(
            @RequestBody(required = false) DriverIdentityRequestCreate request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(driverIdentityAuthService.createIdentityRequest(request)));
    }

    @Operation(summary = "축산관계시설 관리자 본인인증 요청", description = "사전 등록된 휴대전화 번호만 로그인할 수 있습니다.")
    @PostMapping("/livestock/identity/requests")
    public ResponseEntity<ApiResponse<DriverIdentityRequestResponse>> createLivestockIdentityRequest() {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(livestockIdentityAuthService.createIdentityRequest()));
    }
}
