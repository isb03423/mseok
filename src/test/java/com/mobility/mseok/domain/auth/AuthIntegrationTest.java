package com.mobility.mseok.domain.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import com.mobility.mseok.domain.auth.entity.AdminPasswordIdentityRequest;
import com.mobility.mseok.domain.auth.entity.UserAccount;
import com.mobility.mseok.domain.auth.repository.AdminPasswordIdentityRequestRepository;
import com.mobility.mseok.domain.auth.repository.DriverIdentityRequestRepository;
import com.mobility.mseok.domain.auth.repository.PasswordResetTokenRepository;
import com.mobility.mseok.domain.auth.repository.RefreshTokenRepository;
import com.mobility.mseok.domain.auth.repository.UserAccountRepository;
import com.mobility.mseok.domain.auth.service.PortOneIdentityClient;
import com.mobility.mseok.domain.facility.entity.Facility;
import com.mobility.mseok.domain.facility.enums.FacilityType;
import com.mobility.mseok.domain.facility.repository.FacilityRepository;
import com.mobility.mseok.domain.vehicle.repository.VehicleRepository;
import com.mobility.mseok.global.security.UserRole;

import jakarta.servlet.http.Cookie;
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

    private static final String BROWSER_TAB = "/api/auth/browser/12345678-1234-4234-a234-123456789abc";
    private static final String REFRESH_COOKIE = "__Secure-mseok-refresh";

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
    private PasswordResetTokenRepository passwordResetTokenRepository;

    @Autowired
    private AdminPasswordIdentityRequestRepository adminPasswordIdentityRequestRepository;

    @Autowired
    private DriverIdentityRequestRepository driverIdentityRequestRepository;

    @Autowired
    private VehicleRepository vehicleRepository;

    @MockitoSpyBean
    private PortOneIdentityClient portOneIdentityClient;

    private Facility hubFacility;

    @BeforeEach
    void setUp() {
        vehicleRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        passwordResetTokenRepository.deleteAll();
        driverIdentityRequestRepository.deleteAll();
        adminPasswordIdentityRequestRepository.deleteAll();
        userAccountRepository.deleteAll();
        facilityRepository.deleteAll();
        reset(portOneIdentityClient);

        hubFacility = facilityRepository.save(Facility.builder()
                .facilityType(FacilityType.DISINFECTION_HUB)
                .facilityName("홍성 거점소독시설")
                .address("합성 시설 주소")
                .region("충남 홍성군")
                .active(true)
                .build());
    }

    @Test
    void accountManagementAndProfileChangesUseDatabaseAndEnforceAdminScope() throws Exception {
        UserAccount control = userAccountRepository.save(UserAccount.builder()
                .loginId("account-test-admin")
                .passwordHash(passwordEncoder.encode("InitialPass1!"))
                .userName("통합 테스트")
                .role(UserRole.CONTROL_ADMIN)
                .organizationName("합성 기관")
                .phone("01000000001")
                .build());
        String admin = loginForAccountTest("account-test-admin", "InitialPass1!");
        String newUser = """
                {
                    "loginId":"account-test-hub",
                    "userName":"거점 테스트",
                    "phone":"01000000002",
                    "role":"HUB_ADMIN",
                    "facilityId":%d,
                    "password":"InitialPass2!"
                }
                """.formatted(hubFacility.getFacilityId());
        mockMvc.perform(get("/api/admin/users/hubs").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].facilityId").value(hubFacility.getFacilityId()));
        MvcResult created = mockMvc.perform(post("/api/admin/users")
                .header(HttpHeaders.AUTHORIZATION, admin).contentType(MediaType.APPLICATION_JSON).content(newUser))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.phone").value("01000000002"))
                .andReturn();
        long hubId = readData(created).get("userId").asLong();
        mockMvc.perform(post("/api/admin/users")
                .header(HttpHeaders.AUTHORIZATION, admin).contentType(MediaType.APPLICATION_JSON).content(newUser))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LOGIN_ID_ALREADY_EXISTS"));
        mockMvc.perform(get("/api/admin/users").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(2));
        String hub = loginForAccountTest("account-test-hub", "InitialPass2!");
        mockMvc.perform(get("/api/admin/users").header(HttpHeaders.AUTHORIZATION, hub))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/auth/me").header(HttpHeaders.AUTHORIZATION, hub)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"userName":"수정 테스트","phone":"01000000003"}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userName").value("수정 테스트"));
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, hub))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.phone").value("01000000003"));
        mockMvc.perform(post("/api/auth/me/password").header(HttpHeaders.AUTHORIZATION, hub)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"currentPassword":"WrongPass1!","newPassword":"ChangedPass1!"}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CURRENT_PASSWORD_MISMATCH"));
        mockMvc.perform(post("/api/auth/me/password").header(HttpHeaders.AUTHORIZATION, hub)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"currentPassword":"InitialPass2!","newPassword":"ChangedPass1!"}
                        """))
                .andExpect(status().isNoContent());
        assertThat(passwordEncoder.matches("ChangedPass1!", userAccountRepository.findById(hubId)
                .orElseThrow().getPasswordHash())).isTrue();

        mockMvc.perform(patch("/api/admin/users/{id}/role", control.getUserId())
                .header(HttpHeaders.AUTHORIZATION, admin).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"role":"CONTROL_ADMIN"}
                        """))
                .andExpect(status().isBadRequest());
        mockMvc.perform(patch("/api/admin/users/{id}/role", hubId)
                .header(HttpHeaders.AUTHORIZATION, admin).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"role":"CONTROL_ADMIN"}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("CONTROL_ADMIN"));
        mockMvc.perform(patch("/api/auth/me").header(HttpHeaders.AUTHORIZATION, hub)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"userName":"오래된 세션","phone":"01000000003"}
                        """))
                .andExpect(status().isForbidden());
        String promoted = loginForAccountTest("account-test-hub", "ChangedPass1!");
        mockMvc.perform(get("/api/admin/users").header(HttpHeaders.AUTHORIZATION, promoted))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/admin/users/{id}/role", hubId)
                .header(HttpHeaders.AUTHORIZATION, admin).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"role":"HUB_ADMIN"}
                        """))
                .andExpect(status().isBadRequest());
        mockMvc.perform(patch("/api/admin/users/{id}/role", hubId)
                .header(HttpHeaders.AUTHORIZATION, admin).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"role":"HUB_ADMIN","facilityId":%d}
                        """.formatted(hubFacility.getFacilityId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.facilityId").value(hubFacility.getFacilityId()));
        mockMvc.perform(get("/api/admin/users").header(HttpHeaders.AUTHORIZATION, promoted))
                .andExpect(status().isForbidden());
    }

    private String loginForAccountTest(String loginId, String password) throws Exception {
        MvcResult result = mockMvc.perform(post(BROWSER_TAB + "/admin-login").header("X-Mseok-Browser", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"loginId":"%s","password":"%s"}
                        """.formatted(loginId, password)))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + readData(result).get("accessToken").asString();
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
        mockMvc.perform(post(BROWSER_TAB + "/admin-login").header("X-Mseok-Browser", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\":\"hubadmin01\",\"password\":\"WrongPass1!\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));

        // 2. 정상 로그인
        MvcResult loginResult = mockMvc.perform(post(BROWSER_TAB + "/admin-login").header("X-Mseok-Browser", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\":\"hubadmin01\",\"password\":\"InitialPass1!\"}"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode loginData = readData(loginResult);
        String accessToken = loginData.get("accessToken").asString();
        String refreshToken1 = loginResult.getResponse().getCookie(REFRESH_COOKIE).getValue();

        // 3. 내 정보 조회(AUTH-04)
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.loginId").value("hubadmin01"))
                .andExpect(jsonPath("$.data.role").value("HUB_ADMIN"))
                .andExpect(jsonPath("$.data.facilityName").value("홍성 거점소독시설"))
                .andExpect(jsonPath("$.data.facilityAddress").value("합성 시설 주소"))
                .andExpect(jsonPath("$.data.facilityRegion").value("충남 홍성군"))
                .andExpect(jsonPath("$.data.facilityId").value(hubFacility.getFacilityId()));

        // 4. 토큰 재발급 회전(AUTH-02)
        MvcResult refreshResult = mockMvc.perform(post(BROWSER_TAB + "/refresh").header("X-Mseok-Browser", "1")
                .cookie(new Cookie(REFRESH_COOKIE, refreshToken1)))
                .andExpect(status().isOk())
                .andReturn();

        String refreshToken2 = refreshResult.getResponse().getCookie(REFRESH_COOKIE).getValue();
        assertThat(refreshToken2).isNotEqualTo(refreshToken1);

        // 5. 이미 회전된 이전 Refresh 토큰 재사용 차단
        mockMvc.perform(post(BROWSER_TAB + "/refresh").header("X-Mseok-Browser", "1")
                .cookie(new Cookie(REFRESH_COOKIE, refreshToken1)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));

        // 6. 로그아웃 후 새 Refresh 토큰도 폐기 확인(AUTH-03)
        mockMvc.perform(post(BROWSER_TAB + "/logout").header("X-Mseok-Browser", "1")
                .cookie(new Cookie(REFRESH_COOKIE, refreshToken2)))
                .andExpect(status().isNoContent());

        mockMvc.perform(post(BROWSER_TAB + "/refresh").header("X-Mseok-Browser", "1")
                .cookie(new Cookie(REFRESH_COOKIE, refreshToken2)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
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
        MvcResult verify1 = mockMvc.perform(post(BROWSER_TAB + "/driver-verify").header("X-Mseok-Browser", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"authRequestId\":\"" + authRequestId1 + "\"}"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode verify1Data = readData(verify1);
        String driverAccessToken1 = verify1Data.get("accessToken").asString();
        MvcResult profile = mockMvc.perform(get("/api/auth/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + driverAccessToken1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userName").value("테스트운전자"))
                .andReturn();
        long driverUserId1 = readData(profile).get("userId").asLong();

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

        MvcResult verify2 = mockMvc.perform(post(BROWSER_TAB + "/driver-verify").header("X-Mseok-Browser", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"authRequestId\":\"" + authRequestId2 + "\"}"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode verify2Data = readData(verify2);

        String driverAccessToken2 = verify2Data.get("accessToken").asString();
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + driverAccessToken2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(driverUserId1));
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

        mockMvc.perform(post(BROWSER_TAB + "/driver-verify").header("X-Mseok-Browser", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"authRequestId\":\"" + authRequestId + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDENTITY_VERIFICATION_EXPIRED"));

        verify(portOneIdentityClient).fetchVerifiedIdentity(authRequestId);
    }

    @Test
    void administratorPasswordIdentityIssuesSingleUseResetTokenAfterPortOneVerification() throws Exception {
        UserAccount admin = saveRecoveryAdmin();
        MvcResult login = mockMvc.perform(post(BROWSER_TAB + "/admin-login").header("X-Mseok-Browser", "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\":\"test-recovery\",\"password\":\"OldPass123!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String existingRefreshToken = login.getResponse().getCookie(REFRESH_COOKIE).getValue();
        String authRequestId = requestAdminPasswordIdentity("test-recovery");
        doReturn(new PortOneIdentityClient.VerifiedIdentity("복구 테스트", "01000000001"))
                .when(portOneIdentityClient).fetchVerifiedIdentity(authRequestId);

        MvcResult verified = mockMvc.perform(post("/api/auth/admin/password-reset/identity/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"authRequestId\":\"" + authRequestId + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String resetToken = readData(verified).get("resetToken").asString();

        mockMvc.perform(post("/api/auth/admin/password-reset/identity/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"authRequestId\":\"" + authRequestId + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDENTITY_VERIFICATION_EXPIRED"));

        mockMvc.perform(post("/api/auth/admin/password-reset/confirm")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"resetToken":"%s","newPassword":"NewPass123!","newPasswordConfirm":"NewPass123!"}
                        """.formatted(resetToken)))
                .andExpect(status().isNoContent());

        mockMvc.perform(post(BROWSER_TAB + "/refresh").header("X-Mseok-Browser", "1")
                .cookie(new Cookie(REFRESH_COOKIE, existingRefreshToken)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/admin/password-reset/confirm")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"resetToken":"%s","newPassword":"Another789!","newPasswordConfirm":"Another789!"}
                        """.formatted(resetToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_RESET_TOKEN"));

        assertThat(passwordEncoder.matches("NewPass123!", userAccountRepository.findById(admin.getUserId())
                .orElseThrow().getPasswordHash())).isTrue();
        verify(portOneIdentityClient).fetchVerifiedIdentity(authRequestId);
    }

    @Test
    void administratorPasswordIdentityRejectsMismatchedPhoneAndConsumesRequest() throws Exception {
        saveRecoveryAdmin();
        String authRequestId = requestAdminPasswordIdentity("test-recovery");
        doReturn(new PortOneIdentityClient.VerifiedIdentity("복구 테스트", "01000000002"))
                .when(portOneIdentityClient).fetchVerifiedIdentity(authRequestId);

        mockMvc.perform(post("/api/auth/admin/password-reset/identity/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"authRequestId\":\"" + authRequestId + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDENTITY_VERIFICATION_FAILED"));
        assertThat(passwordResetTokenRepository.count()).isZero();
        assertThat(adminPasswordIdentityRequestRepository.findById(authRequestId).orElseThrow().getUsedAt())
                .isNotNull();

        mockMvc.perform(post("/api/auth/admin/password-reset/identity/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"authRequestId\":\"" + authRequestId + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDENTITY_VERIFICATION_EXPIRED"));
        verify(portOneIdentityClient).fetchVerifiedIdentity(authRequestId);
    }

    @Test
    void administratorPasswordIdentityRejectsExpiredAndDriverRequestsWithoutProviderLookup() throws Exception {
        MvcResult driverRequest = mockMvc.perform(post("/api/auth/driver/identity/requests"))
                .andExpect(status().isCreated())
                .andReturn();
        String driverRequestId = readData(driverRequest).get("authRequestId").asString();
        mockMvc.perform(post("/api/auth/admin/password-reset/identity/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"authRequestId\":\"" + driverRequestId + "\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("IDENTITY_VERIFICATION_NOT_FOUND"));

        String expiredId = UUID.randomUUID().toString();
        OffsetDateTime now = OffsetDateTime.now();
        adminPasswordIdentityRequestRepository.save(new AdminPasswordIdentityRequest(
                expiredId, "test-recovery", now.minusMinutes(1), now.minusMinutes(6)));
        mockMvc.perform(post("/api/auth/admin/password-reset/identity/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"authRequestId\":\"" + expiredId + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDENTITY_VERIFICATION_EXPIRED"));
        verify(portOneIdentityClient, never()).fetchVerifiedIdentity(driverRequestId);
        verify(portOneIdentityClient, never()).fetchVerifiedIdentity(expiredId);
    }

    private UserAccount saveRecoveryAdmin() {
        return userAccountRepository.save(UserAccount.builder()
                .loginId("test-recovery")
                .passwordHash(passwordEncoder.encode("OldPass123!"))
                .userName("복구 테스트")
                .role(UserRole.CONTROL_ADMIN)
                .organizationName("합성 기관")
                .phone("010-0000-0001")
                .active(true)
                .build());
    }

    private String requestAdminPasswordIdentity(String loginId) throws Exception {
        doReturn(true).when(portOneIdentityClient).isConfigured();
        MvcResult created = mockMvc.perform(post("/api/auth/admin/password-reset/identity/requests")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\":\"" + loginId + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        return readData(created).get("authRequestId").asString();
    }

    private JsonNode readData(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
    }
}
