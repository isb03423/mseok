package com.mobility.mseok.domain.auth.controller;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.mobility.mseok.domain.auth.dto.AdminLoginRequest;
import com.mobility.mseok.domain.auth.dto.AuthUserResponse;
import com.mobility.mseok.domain.auth.dto.PasswordResetConfirmRequest;
import com.mobility.mseok.domain.auth.dto.TokenResponse;
import com.mobility.mseok.domain.auth.service.AccountRecoveryService;
import com.mobility.mseok.domain.auth.service.AuthService;
import com.mobility.mseok.domain.auth.service.DriverIdentityAuthService;
import com.mobility.mseok.domain.auth.service.LivestockIdentityAuthService;
import com.mobility.mseok.global.exception.GlobalExceptionHandler;
import com.mobility.mseok.global.security.JwtTokenProvider;
import com.mobility.mseok.global.security.SecurityConfig;
import com.mobility.mseok.global.security.SecurityExceptionHandler;
import com.mobility.mseok.global.security.UserRole;

import jakarta.servlet.http.Cookie;

@WebMvcTest(controllers = {AuthController.class, BrowserSessionController.class})
@Import({SecurityConfig.class, JwtTokenProvider.class, SecurityExceptionHandler.class, GlobalExceptionHandler.class})
@ActiveProfiles("test")
class AuthControllerTest {

    private static final String PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON_VALUE;
    private static final String BROWSER_TAB = "/api/auth/browser/12345678-1234-4234-a234-123456789abc";
    private static final String BROWSER_HEADER = "X-Mseok-Browser";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private AccountRecoveryService accountRecoveryService;

    @MockitoBean
    private DriverIdentityAuthService driverIdentityAuthService;

    @MockitoBean
    private LivestockIdentityAuthService livestockIdentityAuthService;

    @Test
    void meEndpointRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void authenticatedUserCanCallMe() throws Exception {
        String bearer = "Bearer " + jwtTokenProvider.issueAccessToken(7L, UserRole.HUB_ADMIN);
        when(authService.getCurrentUser(7L)).thenReturn(
                new AuthUserResponse(7L, "hub01", "홍길동", UserRole.HUB_ADMIN, 10L, "홍성 거점소독시설", "합성 주소", "충남 홍성군", "홍성 거점소독시설",
                        "01000000001"));

        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(7))
                .andExpect(jsonPath("$.data.role").value("HUB_ADMIN"))
                .andExpect(jsonPath("$.data.facilityName").value("홍성 거점소독시설"));

    }

    @Test
    void adminLoginIsPublicAndValidatesInput() throws Exception {
        mockMvc.perform(post(BROWSER_TAB + "/admin-login").header(BROWSER_HEADER, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\":\"\",\"password\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.errors").isArray());

        when(authService.loginAdmin(any(AdminLoginRequest.class)))
                .thenReturn(new TokenResponse("access", "refresh", 1800L));

        mockMvc.perform(post(BROWSER_TAB + "/admin-login").header(BROWSER_HEADER, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\":\"admin01\",\"password\":\"Pass1234!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.accessToken").value("access"));
    }

    @Test
    void browserRefreshRotatesAnHttpOnlyCookieWithoutReturningItInJson() throws Exception {
        when(authService.refreshToken("previous"))
                .thenReturn(new TokenResponse("access", "rotated", 1800L));

        mockMvc.perform(post(BROWSER_TAB + "/refresh").header(BROWSER_HEADER, "1")
                .cookie(new Cookie(BrowserSessionController.COOKIE_NAME, "previous")))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.SET_COOKIE,
                        allOf(containsString("=rotated"), containsString("Path=" + BROWSER_TAB),
                                containsString("Secure"), containsString("HttpOnly"),
                                containsString("SameSite=Strict"))))
                .andExpect(jsonPath("$.data.accessToken").value("access"))
                .andExpect(jsonPath("$.data.refreshToken").doesNotHaveJsonPath());
    }

    @Test
    void browserLogoutRevokesTheCookieWithoutRequiringAnAccessToken() throws Exception {
        mockMvc.perform(post(BROWSER_TAB + "/logout").header(BROWSER_HEADER, "1")
                .cookie(new Cookie(BrowserSessionController.COOKIE_NAME, "rotated")))
                .andExpect(status().isNoContent())
                .andExpect(header().string(HttpHeaders.SET_COOKIE,
                        allOf(containsString("Path=" + BROWSER_TAB), containsString("Max-Age=0"))));
        verify(authService).revokeBrowserRefreshToken("rotated");
    }

    @Test
    void browserRequestsWithOnlyTheCookieDoNotReachAuthService() throws Exception {
        mockMvc.perform(post(BROWSER_TAB + "/refresh")
                .cookie(new Cookie(BrowserSessionController.COOKIE_NAME, "previous")))
                .andExpect(status().is4xxClientError());
        verifyNoInteractions(authService);
    }

    @ParameterizedTest(name = "AUTH-08 비밀번호 길이 {0}자 → {1}")
    @CsvSource({"7, 400", "8, 204", "9, 204", "63, 204", "64, 204", "65, 400"})
    void resetPasswordChecksBothLengthBoundaries(int length, int expectedStatus) throws Exception {
        String password = "x".repeat(length);
        var result = mockMvc.perform(post("/api/auth/admin/password-reset/confirm")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"resetToken":"synthetic-reset","newPassword":"%s","newPasswordConfirm":"%s"}
                        """.formatted(password, password)))
                .andExpect(status().is(expectedStatus));

        if (expectedStatus == 204) {
            verify(accountRecoveryService).confirmPasswordReset(
                    new PasswordResetConfirmRequest("synthetic-reset", password, password));
        } else {
            result.andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(jsonPath("$.errors[*].field",
                            containsInAnyOrder("newPassword", "newPasswordConfirm")));
            verifyNoInteractions(accountRecoveryService);
        }
    }

    @ParameterizedTest(name = "AUTH-01 읽을 수 없는 JSON 본문 {index} → 400")
    @ValueSource(strings = {"", "{\"loginId\":", "[]"})
    void adminLoginRejectsUnreadableJson(String body) throws Exception {
        mockMvc.perform(post(BROWSER_TAB + "/admin-login").header(BROWSER_HEADER, "1")
                .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
        verifyNoInteractions(authService);
    }
}
