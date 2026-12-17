package com.mobility.mseok.domain.auth.service;

import java.net.http.HttpClient;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

import lombok.extern.slf4j.Slf4j;

/**
 * 포트원 V2 본인인증 단건 조회 클라이언트(BE-05: 타임아웃·오류 변환, COM-04: 비밀키·원본 개인정보 로깅 금지).
 */
@Slf4j
@Component
@EnableConfigurationProperties(PortOneProperties.class)
public class PortOneIdentityClient {

    private static final String VERIFIED_STATUS = "VERIFIED";

    private final PortOneProperties properties;
    private final RestClient restClient;

    @Autowired
    public PortOneIdentityClient(PortOneProperties properties) {
        this(properties, buildRestClient(properties));
    }

    PortOneIdentityClient(PortOneProperties properties, RestClient restClient) {
        this.properties = properties;
        this.restClient = restClient;
    }

    public boolean isConfigured() {
        return properties.isConfigured();
    }

    /**
     * 포트원 서버에서 identityVerificationId의 실제 인증 완료 여부와 고객 성명·휴대전화를 검증한다.
     */
    public VerifiedIdentity fetchVerifiedIdentity(String identityVerificationId) {
        if (!properties.isConfigured()) {
            log.error("포트원 V2 API Secret이 설정되지 않았습니다.");
            throw new BusinessException(ErrorCode.EXTERNAL_AUTH_ERROR, "본인인증 연동 설정이 완료되지 않았습니다.");
        }

        PortOneVerificationResponse response = requestVerification(identityVerificationId);
        if (response == null || !VERIFIED_STATUS.equals(response.status()) || response.verifiedCustomer() == null) {
            throw new BusinessException(ErrorCode.IDENTITY_VERIFICATION_FAILED);
        }

        VerifiedCustomer customer = response.verifiedCustomer();
        if (customer.name() == null || customer.name().isBlank()
                || customer.phoneNumber() == null || customer.phoneNumber().isBlank()) {
            throw new BusinessException(ErrorCode.IDENTITY_VERIFICATION_FAILED,
                    "본인인증 결과에 성명 또는 휴대전화 번호가 없습니다.");
        }

        String normalizedPhone = AuthCryptoSupport.normalizePhone(customer.phoneNumber());
        return new VerifiedIdentity(customer.name().trim(), normalizedPhone);
    }

    private PortOneVerificationResponse requestVerification(String identityVerificationId) {
        try {
            return restClient.get()
                    .uri(uriBuilder -> {
                        uriBuilder.path("/identity-verifications/{identityVerificationId}");
                        if (properties.hasStoreId()) {
                            uriBuilder.queryParam("storeId", properties.storeId());
                        }
                        return uriBuilder.build(identityVerificationId);
                    })
                    .header(HttpHeaders.AUTHORIZATION, "PortOne " + properties.apiSecret())
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(PortOneVerificationResponse.class);
        } catch (HttpClientErrorException exception) {
            if (exception.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                throw new BusinessException(ErrorCode.IDENTITY_VERIFICATION_NOT_FOUND);
            }
            if (exception.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value()
                    || exception.getStatusCode().value() == HttpStatus.FORBIDDEN.value()) {
                log.error("포트원 V2 API 인증 실패: status={}", exception.getStatusCode().value());
                throw new BusinessException(ErrorCode.EXTERNAL_AUTH_ERROR);
            }
            log.warn("포트원 V2 본인인증 조회 거절: status={}", exception.getStatusCode().value());
            throw new BusinessException(ErrorCode.IDENTITY_VERIFICATION_FAILED);
        } catch (RestClientException exception) {
            log.error("포트원 V2 본인인증 조회 통신 오류: {}", exception.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.EXTERNAL_AUTH_ERROR);
        }
    }

    private static RestClient buildRestClient(PortOneProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.readTimeout());
        return RestClient.builder()
                .baseUrl(properties.apiBaseUrl())
                .requestFactory(requestFactory)
                .build();
    }

    public record VerifiedIdentity(String driverName, String normalizedPhone) {
    }

    record PortOneVerificationResponse(String status, String id, VerifiedCustomer verifiedCustomer) {
    }

    record VerifiedCustomer(String name, String phoneNumber) {
    }
}
