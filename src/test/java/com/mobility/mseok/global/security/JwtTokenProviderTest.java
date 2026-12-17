package com.mobility.mseok.global.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

class JwtTokenProviderTest {

    private static final String SECRET = Base64.getEncoder()
            .encodeToString("test-only-jwt-secret-key-for-mseok-0001".getBytes(StandardCharsets.US_ASCII));

    private final JwtProperties properties = new JwtProperties(SECRET, Duration.ofMinutes(30), Duration.ofDays(14));
    private final JwtEncoder encoder = NimbusJwtEncoder.withSecretKey(properties.secretKey()).build();
    private final JwtTokenProvider provider = new JwtTokenProvider(encoder, properties);

    @Test
    void parseRefreshTokenReturnsUserId() {
        String refreshToken = provider.issueRefreshToken(42L);

        assertThat(provider.parseRefreshToken(refreshToken)).isEqualTo(42L);
    }

    @Test
    void accessTokenIsNotAcceptedAsRefreshToken() {
        String accessToken = provider.issueAccessToken(42L, UserRole.DRIVER);

        assertThatThrownBy(() -> provider.parseRefreshToken(accessToken)).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_TOKEN);
    }

    @Test
    void tamperedRefreshTokenIsRejected() {
        String refreshToken = provider.issueRefreshToken(42L);
        String tampered = refreshToken.substring(0, refreshToken.length() - 2) + "xx";

        assertThatThrownBy(() -> provider.parseRefreshToken(tampered)).isInstanceOf(BusinessException.class);
    }

    @Test
    void shortSecretIsRejected() {
        String shortSecret = Base64.getEncoder().encodeToString(new byte[16]);
        JwtProperties shortProperties = new JwtProperties(shortSecret, Duration.ofMinutes(30), Duration.ofDays(14));

        assertThatThrownBy(shortProperties::secretKey).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void blankSecretIsRejected() {
        assertThatThrownBy(() -> new JwtProperties(" ", Duration.ofMinutes(30), Duration.ofDays(14)))
                .isInstanceOf(IllegalStateException.class);
    }
}
