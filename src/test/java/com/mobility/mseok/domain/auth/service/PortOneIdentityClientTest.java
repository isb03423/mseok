package com.mobility.mseok.domain.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withUnauthorizedRequest;

import java.time.Duration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;

class PortOneIdentityClientTest {

    private static final String BASE_URL = "https://api.portone.io";
    private static final String SECRET = "test-portone-secret";
    private static final String STORE_ID = "store-test-001";

    private MockRestServiceServer mockServer;
    private PortOneIdentityClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        mockServer = MockRestServiceServer.bindTo(builder).build();
        PortOneProperties properties = new PortOneProperties(BASE_URL, SECRET, STORE_ID, Duration.ofSeconds(3),
                Duration.ofSeconds(5));
        client = new PortOneIdentityClient(properties, builder.build());
    }

    @Test
    void fetchVerifiedIdentityParsesCustomerAndNormalizesInternationalPhone() {
        mockServer.expect(requestTo(BASE_URL + "/identity-verifications/ver-123?storeId=" + STORE_ID))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "PortOne " + SECRET))
                .andRespond(withSuccess("""
                        {
                          "status": "VERIFIED",
                          "id": "ver-123",
                          "verifiedCustomer": {
                            "name": "홍길동",
                            "phoneNumber": "+82 10-9876-5432"
                          }
                        }
                        """, MediaType.APPLICATION_JSON));

        PortOneIdentityClient.VerifiedIdentity identity = client.fetchVerifiedIdentity("ver-123");

        assertThat(identity.driverName()).isEqualTo("홍길동");
        assertThat(identity.normalizedPhone()).isEqualTo("01098765432");
        mockServer.verify();
    }

    @Test
    void nonVerifiedStatusThrowsVerificationFailed() {
        mockServer.expect(requestTo(BASE_URL + "/identity-verifications/ver-pending?storeId=" + STORE_ID))
                .andRespond(withSuccess("{\"status\":\"READY\",\"id\":\"ver-pending\"}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.fetchVerifiedIdentity("ver-pending"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.IDENTITY_VERIFICATION_FAILED);
    }

    @Test
    void notFoundTranslatesToIdentityRequestNotFound() {
        mockServer.expect(requestTo(BASE_URL + "/identity-verifications/missing?storeId=" + STORE_ID))
                .andRespond(withResourceNotFound());

        assertThatThrownBy(() -> client.fetchVerifiedIdentity("missing"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.IDENTITY_VERIFICATION_NOT_FOUND);
    }

    @Test
    void unauthorizedAndServerErrorTranslateToExternalAuthError() {
        mockServer.expect(requestTo(BASE_URL + "/identity-verifications/unauth?storeId=" + STORE_ID))
                .andRespond(withUnauthorizedRequest());

        assertThatThrownBy(() -> client.fetchVerifiedIdentity("unauth"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EXTERNAL_AUTH_ERROR);

        mockServer.reset();
        mockServer.expect(requestTo(BASE_URL + "/identity-verifications/err?storeId=" + STORE_ID))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.fetchVerifiedIdentity("err"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EXTERNAL_AUTH_ERROR);
    }

    @Test
    void missingSecretRejectsBeforeNetworkCall() {
        PortOneProperties unconfigured = new PortOneProperties(BASE_URL, "", "", Duration.ofSeconds(3),
                Duration.ofSeconds(5));
        PortOneIdentityClient unconfiguredClient = new PortOneIdentityClient(unconfigured,
                RestClient.builder().baseUrl(BASE_URL).build());

        assertThat(unconfiguredClient.isConfigured()).isFalse();
        assertThatThrownBy(() -> unconfiguredClient.fetchVerifiedIdentity("ver-1"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EXTERNAL_AUTH_ERROR);
    }
}
