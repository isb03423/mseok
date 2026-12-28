package com.mobility.mseok.domain.auth.controller;

import java.time.Duration;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.auth.dto.AdminLoginRequest;
import com.mobility.mseok.domain.auth.service.AuthService;
import com.mobility.mseok.domain.auth.service.DriverIdentityAuthService;
import com.mobility.mseok.domain.auth.service.LivestockIdentityAuthService;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.response.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;

/**
 * 브라우저의 탭 단위 로그인에 필요한 토큰 재발급 쿠키를 관리한다.
 * 전용 요청 헤더를 요구해 허용된 웹 출처의 JavaScript만 쿠키를 포함해 요청할 수 있게 한다.
 */
@Tag(name = "브라우저 인증", description = "탭 단위 로그인 및 토큰 재발급 쿠키 관리")
@RestController
@RequiredArgsConstructor
@RequestMapping(path = BrowserSessionController.BASE_PATH + "/{tabId}", headers = "X-Mseok-Browser=1")
public class BrowserSessionController {

    public static final String BASE_PATH = "/api/auth/browser";
    static final String COOKIE_NAME = "__Secure-mseok-refresh";

    private final AuthService authService;
    private final DriverIdentityAuthService driverIdentityAuthService;
    private final LivestockIdentityAuthService livestockIdentityAuthService;

    @Operation(summary = "관리자 로그인(AUTH-01)")
    @PostMapping("/admin-login")
    public ResponseEntity<ApiResponse<BrowserToken>> login(@PathVariable UUID tabId,
            @Valid @RequestBody AdminLoginRequest request) {
        var result = authService.loginAdmin(request);
        return tokenResponse(tabId, result.accessToken(), result.expiresIn(), result.refreshToken());
    }

    @Operation(summary = "운전자 본인인증 확인 및 토큰 발급(AUTH-10)")
    @PostMapping("/driver-verify")
    public ResponseEntity<ApiResponse<BrowserToken>> verifyDriver(@PathVariable UUID tabId,
            @Valid @RequestBody BrowserIdentityRequest request) {
        // 브라우저는 요청 단계에서 발급받은 ID로 포트원 인증과 서버 검증을 모두 진행한다.
        var result = driverIdentityAuthService.verifyIdentityRequest(request.authRequestId());
        return tokenResponse(tabId, result.accessToken(), result.expiresIn(), result.refreshToken());
    }

    @Operation(summary = "축산관계시설 관리자 본인인증 확인 및 토큰 발급")
    @PostMapping("/livestock-verify")
    public ResponseEntity<ApiResponse<BrowserToken>> verifyLivestockManager(@PathVariable UUID tabId,
            @Valid @RequestBody BrowserIdentityRequest request) {
        var result = livestockIdentityAuthService.verifyIdentityRequest(request.authRequestId());
        return tokenResponse(tabId, result.accessToken(), result.expiresIn(), result.refreshToken());
    }

    @Operation(summary = "액세스 토큰 재발급(AUTH-02)")
    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<BrowserToken>> refresh(@PathVariable UUID tabId,
            @CookieValue(name = COOKIE_NAME, required = false) String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_TOKEN);
        }
        var result = authService.refreshToken(refreshToken);
        return tokenResponse(tabId, result.accessToken(), result.expiresIn(), result.refreshToken());
    }

    @Operation(summary = "로그아웃(AUTH-03)")
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@PathVariable UUID tabId,
            @CookieValue(name = COOKIE_NAME, required = false) String refreshToken) {
        if (refreshToken != null && !refreshToken.isBlank()) {
            authService.revokeBrowserRefreshToken(refreshToken);
        }
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookie(tabId, "").maxAge(Duration.ZERO).build().toString())
                .cacheControl(CacheControl.noStore())
                .build();
    }

    private static ResponseEntity<ApiResponse<BrowserToken>> tokenResponse(UUID tabId, String accessToken,
            long expiresIn, String refreshToken) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie(tabId, refreshToken).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(new BrowserToken(accessToken, expiresIn)));
    }

    private static ResponseCookie.ResponseCookieBuilder cookie(UUID tabId, String value) {
        // 탭마다 쿠키 경로가 달라 한 브라우저에서 서로 다른 계정으로 로그인해도 토큰을 덮어쓰지 않는다.
        return ResponseCookie.from(COOKIE_NAME, value).httpOnly(true).secure(true).sameSite("Strict")
                .path(BASE_PATH + "/" + tabId);
    }

    public record BrowserToken(String accessToken, long expiresIn) {
    }

    public record BrowserIdentityRequest(@NotBlank @Size(max = 36) String authRequestId) {
    }
}
