package com.mobility.mseok.domain.auth.service;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 포트원 V2 본인인증 연동 설정(COM-04: apiSecret은 .env/환경변수로만 주입하고 로그에 출력하지 않는다).
 */
@ConfigurationProperties("app.portone")
public record PortOneProperties(
        String apiBaseUrl,
        String apiSecret,
        String storeId,
        Duration connectTimeout,
        Duration readTimeout) {

    private static final String DEFAULT_BASE_URL = "https://api.portone.io";
    private static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(5);

    public PortOneProperties {
        apiBaseUrl = (apiBaseUrl == null || apiBaseUrl.isBlank()) ? DEFAULT_BASE_URL : apiBaseUrl.trim();
        connectTimeout = (connectTimeout == null || !connectTimeout.isPositive())
                ? DEFAULT_CONNECT_TIMEOUT
                : connectTimeout;
        readTimeout = (readTimeout == null || !readTimeout.isPositive()) ? DEFAULT_READ_TIMEOUT : readTimeout;
    }

    public boolean isConfigured() {
        return apiSecret != null && !apiSecret.isBlank();
    }

    public boolean hasStoreId() {
        return storeId != null && !storeId.isBlank();
    }
}
