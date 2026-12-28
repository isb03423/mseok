package com.mobility.mseok.global.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.global.exception.GlobalExceptionHandler;
import com.mobility.mseok.global.response.ApiResponse;

/**
 * DB 없이 Security 필터 체인과 오류 응답 형식을 검증한다(BE-16 확인 항목: 변조·만료 토큰, 권한 부족).
 */
@WebMvcTest(controllers = SecurityConfigTest.TestController.class)
@Import({SecurityConfig.class, JwtTokenProvider.class, SecurityExceptionHandler.class, GlobalExceptionHandler.class,
        SecurityConfigTest.TestController.class})
@ActiveProfiles("test")
class SecurityConfigTest {

    private static final String PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Test
    void requestWithoutTokenIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/test/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void malformedTokenIsRejected() throws Exception {
        performWithToken("/api/test/me", "not-a-jwt")
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }

    @Test
    void validAccessTokenAuthenticatesUser() throws Exception {
        String token = jwtTokenProvider.issueAccessToken(1L, UserRole.DRIVER);

        performWithToken("/api/test/me", token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data").value("1"));
    }

    @Test
    void roleWithoutPermissionIsForbidden() throws Exception {
        String token = jwtTokenProvider.issueAccessToken(1L, UserRole.DRIVER);

        performWithToken("/api/test/hub", token)
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @Test
    void roleWithPermissionIsAllowed() throws Exception {
        String token = jwtTokenProvider.issueAccessToken(2L, UserRole.HUB_ADMIN);

        performWithToken("/api/test/hub", token)
                .andExpect(status().isOk());
    }

    @Test
    void refreshTokenCannotBeUsedAsAccessToken() throws Exception {
        String refreshToken = jwtTokenProvider.issueRefreshToken(1L);

        performWithToken("/api/test/me", refreshToken)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }

    @Test
    void expiredTokenIsRejected() throws Exception {
        // 기본 검증기는 60초의 시계 오차를 허용하므로 충분히 지난 시각으로 만든다.
        Instant issuedAt = Instant.now().minus(2, ChronoUnit.HOURS);
        JwtClaimsSet claims = accessClaims(issuedAt, issuedAt.plus(1, ChronoUnit.HOURS));

        performWithToken("/api/test/me", encode(jwtEncoder, claims))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }

    @Test
    void tokenSignedWithOtherKeyIsRejected() throws Exception {
        JwtEncoder otherEncoder = NimbusJwtEncoder.withSecretKey(new SecretKeySpec(new byte[32], "HmacSHA256")).build();
        Instant now = Instant.now();
        JwtClaimsSet claims = accessClaims(now, now.plus(1, ChronoUnit.HOURS));

        performWithToken("/api/test/me", encode(otherEncoder, claims))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }

    @Test
    void corsPreflightAllowsConfiguredOrigin() throws Exception {
        mockMvc.perform(options("/api/test/me")
                .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, Last-Event-ID"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"));
    }

    @Test
    void corsPreflightRejectsUnknownOrigin() throws Exception {
        mockMvc.perform(options("/api/test/me")
                .header(HttpHeaders.ORIGIN, "http://evil.example")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isForbidden());
    }

    @Test
    void livestockIdentityEndpointsArePublic() throws Exception {
        mockMvc.perform(post("/api/auth/livestock/identity/requests"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/auth/browser/12345678-1234-4234-a234-123456789abc/livestock-verify"))
                .andExpect(status().isOk());
    }

    @Test
    void livestockManagementRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/admin/livestock-managers"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    private ResultActions performWithToken(String path, String token) throws Exception {
        return mockMvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private JwtClaimsSet accessClaims(Instant issuedAt, Instant expiresAt) {
        return JwtClaimsSet.builder()
                .subject("1")
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .claim(JwtTokenProvider.TOKEN_TYPE_CLAIM, JwtTokenProvider.ACCESS_TOKEN_TYPE)
                .claim(JwtTokenProvider.ROLE_CLAIM, UserRole.DRIVER.name())
                .build();
    }

    private String encode(JwtEncoder encoder, JwtClaimsSet claims) {
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    @RestController
    static class TestController {

        @PostMapping({"/api/auth/livestock/identity/requests", "/api/auth/browser/{tabId}/livestock-verify"})
        ApiResponse<String> livestockPublic() {
            return ApiResponse.success("ok");
        }

        @GetMapping("/api/test/me")
        ApiResponse<String> me(@AuthenticationPrincipal Jwt jwt) {
            return ApiResponse.success(jwt.getSubject());
        }

        @PreAuthorize("hasRole('HUB_ADMIN')")
        @GetMapping("/api/test/hub")
        ApiResponse<String> hub() {
            return ApiResponse.success("ok");
        }
    }
}
