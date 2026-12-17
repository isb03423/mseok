package com.mobility.mseok.global.security;

import java.time.Duration;
import java.util.Base64;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * application.yaml의 jwt.* 설정. 비밀값은 .env 또는 환경변수 JWT_SECRET으로만 주입한다(COM-04).
 */
@ConfigurationProperties("jwt")
public record JwtProperties(String secret, Duration accessTokenExpiration, Duration refreshTokenExpiration) {

    /** HS256은 256비트(32바이트) 이상의 키가 필요하다. */
    private static final int MIN_SECRET_BYTES = 32;

    public JwtProperties {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("JWT_SECRET이 설정되지 않았습니다. .env.example을 참고하세요.");
        }
        if (accessTokenExpiration == null || !accessTokenExpiration.isPositive() || refreshTokenExpiration == null
                || !refreshTokenExpiration.isPositive()) {
            throw new IllegalStateException("JWT 만료 시간은 0보다 커야 합니다.");
        }
    }

    public SecretKey secretKey() {
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(secret);
        } catch (IllegalArgumentException exception) {
            // 예외 메시지에 비밀값이 섞이지 않도록 원인 예외를 그대로 노출하지 않는다.
            throw new IllegalStateException("JWT_SECRET은 Base64 형식이어야 합니다.");
        }
        if (keyBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("JWT_SECRET은 디코딩 후 " + MIN_SECRET_BYTES + "바이트 이상이어야 합니다.");
        }
        return new SecretKeySpec(keyBytes, "HmacSHA256");
    }
}
