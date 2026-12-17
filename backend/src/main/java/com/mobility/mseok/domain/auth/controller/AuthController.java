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

import com.mobility.mseok.domain.auth.dto.AdminFindIdRequest;
import com.mobility.mseok.domain.auth.dto.AdminFindIdResponse;
import com.mobility.mseok.domain.auth.dto.AdminLoginRequest;
import com.mobility.mseok.domain.auth.dto.AdminLoginResponse;
import com.mobility.mseok.domain.auth.dto.AuthUserResponse;
import com.mobility.mseok.domain.auth.dto.DriverIdentityRequestCreate;
import com.mobility.mseok.domain.auth.dto.DriverIdentityRequestResponse;
import com.mobility.mseok.domain.auth.dto.DriverIdentityVerifyRequest;
import com.mobility.mseok.domain.auth.dto.DriverIdentityVerifyResponse;
import com.mobility.mseok.domain.auth.dto.LogoutRequest;
import com.mobility.mseok.domain.auth.dto.PasswordResetConfirmRequest;
import com.mobility.mseok.domain.auth.dto.PasswordResetVerifyRequest;
import com.mobility.mseok.domain.auth.dto.PasswordResetVerifyResponse;
import com.mobility.mseok.domain.auth.dto.SmsVerificationRequest;
import com.mobility.mseok.domain.auth.dto.SmsVerificationResponse;
import com.mobility.mseok.domain.auth.dto.TokenRefreshRequest;
import com.mobility.mseok.domain.auth.dto.TokenResponse;
import com.mobility.mseok.domain.auth.service.AccountRecoveryService;
import com.mobility.mseok.domain.auth.service.AuthService;
import com.mobility.mseok.domain.auth.service.DriverIdentityAuthService;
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

    @Operation(summary = "관리자 로그인(AUTH-01)")
    @PostMapping("/admin/login")
    public ApiResponse<AdminLoginResponse> loginAdmin(@Valid @RequestBody AdminLoginRequest request) {
        return ApiResponse.success(authService.loginAdmin(request));
    }

    @Operation(summary = "액세스 토큰 재발급(AUTH-02)")
    @PostMapping("/token/refresh")
    public ApiResponse<TokenResponse> refreshToken(@Valid @RequestBody TokenRefreshRequest request) {
        return ApiResponse.success(authService.refreshToken(request));
    }

    @Operation(summary = "로그아웃(AUTH-03)")
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal Jwt jwt,
            @RequestBody(required = false) LogoutRequest request) {
        Long userId = JwtTokenProvider.extractUserId(jwt);
        authService.logout(userId, request);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "현재 로그인 사용자 정보 조회(AUTH-04)")
    @GetMapping("/me")
    public ApiResponse<AuthUserResponse> getCurrentUser(@AuthenticationPrincipal Jwt jwt) {
        Long userId = JwtTokenProvider.extractUserId(jwt);
        return ApiResponse.success(authService.getCurrentUser(userId));
    }

    @Operation(summary = "휴대폰 인증번호 발송(AUTH-05)")
    @PostMapping("/sms-verifications")
    public ResponseEntity<ApiResponse<SmsVerificationResponse>> sendSmsVerification(
            @Valid @RequestBody SmsVerificationRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(accountRecoveryService.sendSmsVerification(request)));
    }

    @Operation(summary = "관리자 아이디 찾기(AUTH-06)")
    @PostMapping("/admin/find-id")
    public ApiResponse<AdminFindIdResponse> findAdminId(@Valid @RequestBody AdminFindIdRequest request) {
        return ApiResponse.success(accountRecoveryService.findAdminId(request));
    }

    @Operation(summary = "관리자 비밀번호 재설정 본인확인(AUTH-07)")
    @PostMapping("/admin/password-reset/verify")
    public ApiResponse<PasswordResetVerifyResponse> verifyPasswordReset(
            @Valid @RequestBody PasswordResetVerifyRequest request) {
        return ApiResponse.success(accountRecoveryService.verifyPasswordReset(request));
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

    @Operation(summary = "운전자 본인인증 확인 및 토큰 발급(AUTH-10)", description = "포트원 V2 · KG이니시스 통합인증 결과를 검증한 뒤 운전자 JWT를 발급합니다.")
    @PostMapping("/driver/identity/verify")
    public ApiResponse<DriverIdentityVerifyResponse> verifyDriverIdentity(
            @Valid @RequestBody DriverIdentityVerifyRequest request) {
        return ApiResponse.success(driverIdentityAuthService.verifyIdentityRequest(request));
    }
}
