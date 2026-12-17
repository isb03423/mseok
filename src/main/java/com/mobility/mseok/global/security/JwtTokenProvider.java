package com.mobility.mseok.global.security;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import javax.crypto.SecretKey;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

/**
 * Access·Refresh 토큰을 발급한다(BE-16).
 * Access 토큰 검증은 Spring Security Resource Server가 SecurityConfig의 JwtDecoder로 수행하고, 여기서는 Refresh 토큰 해석만 제공한다.
 *
 * <p>
 * token_type 클레임으로 두 토큰을 구분해 Refresh 토큰을 API 호출에 쓰거나 그 반대로 쓰는 것을 막는다.
 * Refresh 토큰의 저장·회전·폐기 정책은 인증 설계(F-26) 확정 후 로그인 API와 함께 구현한다.
 */
@Component
public class JwtTokenProvider {

    public static final String ROLE_CLAIM = "role";
    public static final String TOKEN_TYPE_CLAIM = "token_type";
    public static final String ACCESS_TOKEN_TYPE = "access";
    public static final String REFRESH_TOKEN_TYPE = "refresh";

    private final JwtEncoder jwtEncoder;
    private final JwtDecoder refreshTokenDecoder;
    private final JwtProperties jwtProperties;

    public JwtTokenProvider(JwtEncoder jwtEncoder, JwtProperties jwtProperties) {
        this.jwtEncoder = jwtEncoder;
        this.jwtProperties = jwtProperties;
        this.refreshTokenDecoder = createDecoder(jwtProperties.secretKey(), REFRESH_TOKEN_TYPE);
    }

    /**
     * 서명(HS256), 만료 시각(exp)과 token_type을 함께 검증하는 디코더를 만든다.
     */
    static JwtDecoder createDecoder(SecretKey secretKey, String tokenType) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(secretKey).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefault(),
                new JwtClaimValidator<Object>(TOKEN_TYPE_CLAIM, tokenType::equals)));
        return decoder;
    }

    public String issueAccessToken(Long userId, UserRole role) {
        JwtClaimsSet claims = baseClaims(userId, ACCESS_TOKEN_TYPE, jwtProperties.accessTokenExpiration())
                .claim(ROLE_CLAIM, role.name()).build();
        return encode(claims);
    }

    public String issueRefreshToken(Long userId) {
        JwtClaimsSet claims = baseClaims(userId, REFRESH_TOKEN_TYPE, jwtProperties.refreshTokenExpiration()).build();
        return encode(claims);
    }

    /**
     * 인증된 JWT의 subject에서 사용자 ID를 꺼낸다. 숫자가 아니면 INVALID_TOKEN 오류가 된다.
     */
    public static Long extractUserId(Jwt jwt) {
        if (jwt == null || jwt.getSubject() == null) {
            throw new BusinessException(ErrorCode.INVALID_TOKEN);
        }
        try {
            return Long.valueOf(jwt.getSubject());
        } catch (NumberFormatException exception) {
            throw new BusinessException(ErrorCode.INVALID_TOKEN);
        }
    }

    /**
     * Refresh 토큰을 검증하고 사용자 ID를 반환한다. 위조·만료·Access 토큰이면 INVALID_TOKEN 오류가 된다.
     */
    public Long parseRefreshToken(String refreshToken) {
        try {
            return Long.valueOf(refreshTokenDecoder.decode(refreshToken).getSubject());
        } catch (JwtException | NumberFormatException exception) {
            throw new BusinessException(ErrorCode.INVALID_TOKEN);
        }
    }

    public long accessTokenExpirationSeconds() {
        return jwtProperties.accessTokenExpiration().toSeconds();
    }

    public Duration refreshTokenExpiration() {
        return jwtProperties.refreshTokenExpiration();
    }

    private JwtClaimsSet.Builder baseClaims(Long userId, String tokenType, Duration expiration) {
        Instant now = Instant.now();
        return JwtClaimsSet.builder()
                .id(UUID.randomUUID().toString())
                .subject(String.valueOf(userId))
                .issuedAt(now)
                .expiresAt(now.plus(expiration))
                .claim(TOKEN_TYPE_CLAIM, tokenType);
    }

    private String encode(JwtClaimsSet claims) {
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
