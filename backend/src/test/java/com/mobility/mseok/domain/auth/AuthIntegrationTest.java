package com.mobility.mseok.domain.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.mobility.mseok.TestcontainersConfiguration;
import com.mobility.mseok.domain.auth.entity.UserAccount;
import com.mobility.mseok.domain.auth.enums.SmsVerificationPurpose;
import com.mobility.mseok.domain.auth.repository.DriverIdentityRequestRepository;
import com.mobility.mseok.domain.auth.repository.PasswordResetTokenRepository;
import com.mobility.mseok.domain.auth.repository.RefreshTokenRepository;
import com.mobility.mseok.domain.auth.repository.SmsVerificationRepository;
import com.mobility.mseok.domain.auth.repository.UserAccountRepository;
import com.mobility.mseok.domain.auth.service.PortOneIdentityClient;
import com.mobility.mseok.domain.auth.service.SmsCodeSender;
import com.mobility.mseok.domain.facility.entity.Facility;
import com.mobility.mseok.domain.facility.enums.FacilityType;
import com.mobility.mseok.domain.facility.repository.FacilityRepository;
import com.mobility.mseok.domain.vehicle.repository.VehicleRepository;
import com.mobility.mseok.global.security.UserRole;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 실제 PostgreSQL(Testcontainers)과 Flyway 마이그레이션 위에서 AUTH-01 ~ AUTH-10 전체 흐름을 검증한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class AuthIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private FacilityRepository facilityRepository;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private SmsVerificationRepository smsVerificationRepository;

    @Autowired
    private PasswordResetTokenRepository passwordResetTokenRepository;

    @Autowired
    private DriverIdentityRequestRepository driverIdentityRequestRepository;

    @Autowired
    private VehicleRepository vehicleRepository;

    @MockitoSpyBean
    private SmsCodeSender smsCodeSender;

    @MockitoSpyBean
    private PortOneIdentityClient portOneIdentityClient;

    private Facility hubFacility;

    @BeforeEach
    void setUp() {
        vehicleRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        passwordResetTokenRepository.deleteAll();
        smsVerificationRepository.deleteAll();
        driverIdentityRequestRepository.deleteAll();
        userAccountRepository.deleteAll();
        facilityRepository.deleteAll();
        reset(smsCodeSender, portOneIdentityClient);

        hubFacility = facilityRepository.save(Facility.builder()
                .facilityType(FacilityType.DISINFECTION_HUB)
                .facilityName("홍성 거점소독시설")
                .region("충남 홍성군")
                .active(true)
                .build());
    }

    @Test
    void adminLoginRefreshMeAndLogoutFlowWorksWithTokenRotation() throws Exception {
        userAccountRepository.save(UserAccount.builder()
                .loginId("hubadmin01")
                .passwordHash(passwordEncoder.encode("InitialPass1!"))
                .userName("김거점")
                .role(UserRole.HUB_ADMIN)
                .facility(hubFacility)
                .phone("01011112222")
                .active(true)
                .build());

        // 1. 잘못된 비밀번호 거절
        mockMvc.perform(post("/api/auth/admin/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\":\"hubadmin01\",\"password\":\"WrongPass1!\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));

        // 2. 정상 로그인
        MvcResult loginResult = mockMvc.perform(post("/api/auth/admin/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\":\"hubadmin01\",\"password\":\"InitialPass1!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.role").value("HUB_ADMIN"))
                .andExpect(jsonPath("$.data.user.facilityName").value("홍성 거점소독시설"))
                .andReturn();

        JsonNode loginData = readData(loginResult);
        String accessToken = loginData.get("accessToken").asString();
        String refreshToken1 = loginData.get("refreshToken").asString();

        // 3. 내 정보 조회(AUTH-04)
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.loginId").value("hubadmin01"))
                .andExpect(jsonPath("$.data.facilityId").value(hubFacility.getFacilityId()));

        // 4. 토큰 재발급 회전(AUTH-02)
        MvcResult refreshResult = mockMvc.perform(post("/api/auth/token/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + refreshToken1 + "\"}"))
                .andExpect(status().isOk())
                .andReturn();

        String refreshToken2 = readData(refreshResult).get("refreshToken").asString();
        assertThat(refreshToken2).isNotEqualTo(refreshToken1);

        // 5. 이미 회전된 이전 Refresh 토큰 재사용 차단
        mockMvc.perform(post("/api/auth/token/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + refreshToken1 + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));

        // 6. 로그아웃 후 새 Refresh 토큰도 폐기 확인(AUTH-03)
        mockMvc.perform(post("/api/auth/logout")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + refreshToken2 + "\"}"))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/auth/token/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + refreshToken2 + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }

    @Test
    void smsCooldownFindIdAndPasswordResetRevokesExistingSessions() throws Exception {
        userAccountRepository.save(UserAccount.builder()
                .loginId("govadmin01")
                .passwordHash(passwordEncoder.encode("OldPass123!"))
                .userName("이정부")
                .role(UserRole.CONTROL_ADMIN)
                .organizationName("충청남도청")
                .phone("01033334444")
                .active(true)
                .build());

        // 기존 로그인 세션 생성
        MvcResult loginResult = mockMvc.perform(post("/api/auth/admin/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\":\"govadmin01\",\"password\":\"OldPass123!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String existingRefreshToken = readData(loginResult).get("refreshToken").asString();

        // 1. 아이디 찾기 SMS 발송(AUTH-05)
        MvcResult smsFindResult = mockMvc.perform(post("/api/auth/sms-verifications")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"purpose\":\"FIND_ID\",\"phone\":\"010-3333-4444\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String findVerificationId = readData(smsFindResult).get("verificationId").asString();
        String findCode = captureLastSmsCode("01033334444", SmsVerificationPurpose.FIND_ID);

        // 쿨다운 내 즉시 재요청 시 429
        mockMvc.perform(post("/api/auth/sms-verifications")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"purpose\":\"FIND_ID\",\"phone\":\"010-3333-4444\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));

        // 잘못된 인증번호 입력 시 실패 횟수 기록 확인
        String wrongCode = findCode.equals("000000") ? "999999" : "000000";
        mockMvc.perform(post("/api/auth/admin/find-id")
                .contentType(MediaType.APPLICATION_JSON)
                .content(String.format("""
                        {
                          "role": "CONTROL_ADMIN",
                          "organizationName": "충청남도청",
                          "userName": "이정부",
                          "phone": "010-3333-4444",
                          "verificationId": "%s",
                          "verificationCode": "%s"
                        }
                        """, findVerificationId, wrongCode)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SMS_VERIFICATION_MISMATCH"));
        assertThat(smsVerificationRepository.findById(findVerificationId).orElseThrow().getAttemptCount()).isEqualTo(1);

        // 2. 정상 아이디 찾기(AUTH-06)
        mockMvc.perform(post("/api/auth/admin/find-id")
                .contentType(MediaType.APPLICATION_JSON)
                .content(String.format("""
                        {
                          "role": "CONTROL_ADMIN",
                          "organizationName": "충청남도청",
                          "userName": "이정부",
                          "phone": "010-3333-4444",
                          "verificationId": "%s",
                          "verificationCode": "%s"
                        }
                        """, findVerificationId, findCode)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.maskedLoginId").value("govad***"));

        // 3. 비밀번호 재설정용 SMS 발송 및 본인확인(AUTH-07)
        smsVerificationRepository.deleteAll();
        MvcResult smsResetResult = mockMvc.perform(post("/api/auth/sms-verifications")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"purpose\":\"RESET_PASSWORD\",\"phone\":\"010-3333-4444\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String resetVerificationId = readData(smsResetResult).get("verificationId").asString();
        String resetCode = captureLastSmsCode("01033334444", SmsVerificationPurpose.RESET_PASSWORD);

        MvcResult verifyResetResult = mockMvc.perform(post("/api/auth/admin/password-reset/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content(String.format("""
                        {
                          "role": "CONTROL_ADMIN",
                          "organizationName": "충청남도청",
                          "userName": "이정부",
                          "loginId": "govadmin01",
                          "phone": "010-3333-4444",
                          "verificationId": "%s",
                          "verificationCode": "%s"
                        }
                        """, resetVerificationId, resetCode)))
                .andExpect(status().isOk())
                .andReturn();
        String resetToken = readData(verifyResetResult).get("resetToken").asString();

        // 4. 새 비밀번호 변경(AUTH-08)
        mockMvc.perform(post("/api/auth/admin/password-reset/confirm")
                .contentType(MediaType.APPLICATION_JSON)
                .content(String.format("""
                        {
                          "resetToken": "%s",
                          "newPassword": "NewPass456!",
                          "newPasswordConfirm": "NewPass456!"
                        }
                        """, resetToken)))
                .andExpect(status().isNoContent());

        // 5. 기존 Refresh 토큰 무효화 + 새 비밀번호 로그인 성공 + 재설정 토큰 재사용 차단
        mockMvc.perform(post("/api/auth/token/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + existingRefreshToken + "\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/admin/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\":\"govadmin01\",\"password\":\"NewPass456!\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/admin/password-reset/confirm")
                .contentType(MediaType.APPLICATION_JSON)
                .content(String.format("""
                        {
                          "resetToken": "%s",
                          "newPassword": "Another789!",
                          "newPasswordConfirm": "Another789!"
                        }
                        """, resetToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_RESET_TOKEN"));
    }

    @Test
    void driverIdentityAuthIssuesDriverJwtAndReusesAccountForVehicleOwnership() throws Exception {
        // 1. 본인인증 요청 생성(AUTH-09)
        MvcResult request1 = mockMvc.perform(post("/api/auth/driver/identity/requests")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"serviceType\":\"VEHICLE_REGISTER\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn();
        String authRequestId1 = readData(request1).get("authRequestId").asString();

        // 2. 본인인증 확인 완료(AUTH-10)
        MvcResult verify1 = mockMvc.perform(post("/api/auth/driver/identity/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content(String.format("""
                        {
                          "authRequestId": "%s",
                          "driverName": "김운전",
                          "phone": "010-5555-6666"
                        }
                        """, authRequestId1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.driver.driverName").value("김운전"))
                .andExpect(jsonPath("$.data.driver.maskedPhone").value("010-****-6666"))
                .andReturn();

        JsonNode verify1Data = readData(verify1);
        String driverAccessToken1 = verify1Data.get("accessToken").asString();
        long driverUserId1 = verify1Data.get("driver").get("userId").asLong();

        // 3. 발급받은 운전자 JWT로 기존 차량 등록 API(DRV-02) 호출
        mockMvc.perform(post("/api/me/vehicles")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + driverAccessToken1)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"plateNumber\":\"12가 3456\",\"vehicleType\":\"VT01\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.plateNumber").value("12가3456"));

        // 4. 동일 전화번호로 재인증 시 같은 운전자 ID가 유지되고 기존 차량이 조회된다.
        MvcResult request2 = mockMvc.perform(post("/api/auth/driver/identity/requests"))
                .andExpect(status().isCreated())
                .andReturn();
        String authRequestId2 = readData(request2).get("authRequestId").asString();

        MvcResult verify2 = mockMvc.perform(post("/api/auth/driver/identity/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content(String.format("""
                        {
                          "authRequestId": "%s",
                          "driverName": "김운전",
                          "phone": "010-5555-6666"
                        }
                        """, authRequestId2)))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode verify2Data = readData(verify2);
        assertThat(verify2Data.get("driver").get("userId").asLong()).isEqualTo(driverUserId1);

        String driverAccessToken2 = verify2Data.get("accessToken").asString();
        mockMvc.perform(get("/api/me/vehicles")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + driverAccessToken2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.registered").value(true))
                .andExpect(jsonPath("$.data.vehicles[0].plateNumber").value("12가3456"));
    }

    @Test
    void driverIdentityAuthUsesPortOneClientWhenConfigured() throws Exception {
        MvcResult req = mockMvc.perform(post("/api/auth/driver/identity/requests"))
                .andExpect(status().isCreated())
                .andReturn();
        String authRequestId = readData(req).get("authRequestId").asString();

        doReturn(true).when(portOneIdentityClient).isConfigured();
        doReturn(new PortOneIdentityClient.VerifiedIdentity("박포트원", "01077778888"))
                .when(portOneIdentityClient)
                .fetchVerifiedIdentity(authRequestId);

        mockMvc.perform(post("/api/auth/driver/identity/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"authRequestId\":\"" + authRequestId + "\",\"identityVerificationId\":\"other-request\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDENTITY_VERIFICATION_FAILED"));

        MvcResult browserLogin = mockMvc.perform(post("/api/auth/browser/{tabId}/driver-verify", UUID.randomUUID())
                .header("X-Mseok-Browser", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"authRequestId\":\"" + authRequestId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(cookie().httpOnly("__Secure-mseok-refresh", true))
                .andExpect(cookie().secure("__Secure-mseok-refresh", true))
                .andReturn();
        String driverToken = readData(browserLogin).get("accessToken").asString();

        mockMvc.perform(get("/api/me/vehicles").header(HttpHeaders.AUTHORIZATION, "Bearer " + driverToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.registered").value(false));

        mockMvc.perform(post("/api/auth/driver/identity/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"authRequestId\":\"" + authRequestId + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDENTITY_VERIFICATION_EXPIRED"));

        verify(portOneIdentityClient, never()).fetchVerifiedIdentity("other-request");
        verify(portOneIdentityClient).fetchVerifiedIdentity(authRequestId);
    }

    private JsonNode readData(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
    }

    private String captureLastSmsCode(String phone, SmsVerificationPurpose purpose) {
        ArgumentCaptor<String> codeCaptor = ArgumentCaptor.forClass(String.class);
        verify(smsCodeSender, atLeastOnce()).send(eq(phone), eq(purpose), codeCaptor.capture());
        return codeCaptor.getAllValues().getLast();
    }
}
