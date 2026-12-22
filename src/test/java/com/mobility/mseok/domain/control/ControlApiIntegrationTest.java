package com.mobility.mseok.domain.control;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.sql.Types;
import java.time.OffsetDateTime;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.mobility.mseok.TestcontainersConfiguration;
import com.mobility.mseok.domain.auth.entity.UserAccount;
import com.mobility.mseok.domain.auth.repository.UserAccountRepository;
import com.mobility.mseok.domain.control.support.ControlClock;
import com.mobility.mseok.domain.facility.entity.Facility;
import com.mobility.mseok.domain.facility.enums.FacilityType;
import com.mobility.mseok.domain.facility.repository.FacilityRepository;
import com.mobility.mseok.domain.vehicle.entity.Vehicle;
import com.mobility.mseok.domain.vehicle.enums.VehicleType;
import com.mobility.mseok.domain.vehicle.repository.VehicleRepository;
import com.mobility.mseok.domain.vehicle.service.DriverTravelPlanService;
import com.mobility.mseok.global.security.JwtTokenProvider;
import com.mobility.mseok.global.security.UserRole;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 실제 PostgreSQL(Testcontainers)과 V4 스키마 위에서 COM-01~05, HUB-01/11/16, ADM-01~14 전체 API를 검증한다.
 */
@SpringBootTest(properties = "app.gps.api-key=synthetic-gps-stream-test-key")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ControlApiIntegrationTest {

    private static final String GPS_STREAM = "/api/admin/gps/realtime/stream";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private FacilityRepository facilityRepository;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private VehicleRepository vehicleRepository;

    @Autowired
    private DriverTravelPlanService driverTravelPlans;

    @Autowired
    private ControlClock clock;

    private Facility hubA;
    private Facility hubB;
    private Facility checkpointA;
    private Facility inactiveHub;

    private UserAccount controlAdmin;
    private UserAccount hubAdminA;
    private UserAccount hubAdminB;
    private UserAccount driver;

    private String controlToken;
    private String hubAToken;
    private String hubBToken;
    private String driverToken;

    private Vehicle vehicleA;
    private Vehicle vehicleB;
    private long policyId;
    private long validDisinfectionId;
    private long expiredDisinfectionId;
    private long unissuedDisinfectionId;
    private long violationEntryAId;
    private long violationEntryBId;
    private long fulfilledEntryAId;
    private long globalNotifId;
    private long hubANotifId;
    private long hubBNotifId;

    @BeforeEach
    void setUp() {
        cleanTables();
        OffsetDateTime now = clock.now();
        OffsetDateTime todayMorning = clock.startOfDay(clock.today()).plusHours(9);
        OffsetDateTime yesterdayMorning = clock.startOfDay(clock.today().minusDays(1)).plusHours(9);

        hubA = facilityRepository.save(Facility.builder()
                .facilityType(FacilityType.DISINFECTION_HUB)
                .facilityName("홍성 거점소독시설")
                .address("충남 홍성군 홍북읍 1")
                .latitude(new BigDecimal("36.601300"))
                .longitude(new BigDecimal("126.660800"))
                .region("충남 홍성군")
                .active(true)
                .build());
        hubB = facilityRepository.save(Facility.builder()
                .facilityType(FacilityType.DISINFECTION_HUB)
                .facilityName("천안 거점소독시설")
                .address("충남 천안시 동남구 2")
                .latitude(new BigDecimal("36.815100"))
                .longitude(new BigDecimal("127.113900"))
                .region("충남 천안시")
                .active(true)
                .build());
        checkpointA = facilityRepository.save(Facility.builder()
                .facilityType(FacilityType.CHECKPOINT)
                .facilityName("홍성 통제초소")
                .address("충남 홍성군 광천읍 3")
                .latitude(new BigDecimal("36.511000"))
                .longitude(new BigDecimal("126.612000"))
                .region("충남 홍성군")
                .active(true)
                .build());
        inactiveHub = facilityRepository.save(Facility.builder()
                .facilityType(FacilityType.DISINFECTION_HUB)
                .facilityName("서산 임시중단 거점")
                .address("충남 서산시 4")
                .latitude(new BigDecimal("36.784500"))
                .longitude(new BigDecimal("126.450300"))
                .region("충남 서산시")
                .active(false)
                .build());

        controlAdmin = userAccountRepository.save(UserAccount.builder()
                .loginId("ctrl01")
                .passwordHash(passwordEncoder.encode("Pass1234!"))
                .userName("관제관리자")
                .role(UserRole.CONTROL_ADMIN)
                .organizationName("충청남도청")
                .phone("01011112222")
                .active(true)
                .build());
        hubAdminA = userAccountRepository.save(UserAccount.builder()
                .loginId("huba01")
                .passwordHash(passwordEncoder.encode("Pass1234!"))
                .userName("홍성거점장")
                .role(UserRole.HUB_ADMIN)
                .facility(hubA)
                .phone("01022223333")
                .active(true)
                .build());
        hubAdminB = userAccountRepository.save(UserAccount.builder()
                .loginId("hubb01")
                .passwordHash(passwordEncoder.encode("Pass1234!"))
                .userName("천안거점장")
                .role(UserRole.HUB_ADMIN)
                .facility(hubB)
                .phone("01033334444")
                .active(true)
                .build());
        driver = userAccountRepository.save(UserAccount.builder()
                .userName("홍길동")
                .role(UserRole.DRIVER)
                .phone("01099998888")
                .active(true)
                .build());

        controlToken = "Bearer " + jwtTokenProvider.issueAccessToken(controlAdmin.getUserId(), UserRole.CONTROL_ADMIN);
        hubAToken = "Bearer " + jwtTokenProvider.issueAccessToken(hubAdminA.getUserId(), UserRole.HUB_ADMIN);
        hubBToken = "Bearer " + jwtTokenProvider.issueAccessToken(hubAdminB.getUserId(), UserRole.HUB_ADMIN);
        driverToken = "Bearer " + jwtTokenProvider.issueAccessToken(driver.getUserId(), UserRole.DRIVER);

        vehicleA = vehicleRepository.save(Vehicle.builder()
                .ownerUserId(driver.getUserId())
                .plateNo("12가3456")
                .vehicleType(VehicleType.VT01)
                .homeFacilityId(hubA.getFacilityId())
                .registeredAt(yesterdayMorning)
                .build());
        vehicleB = vehicleRepository.save(Vehicle.builder()
                .ownerUserId(driver.getUserId())
                .plateNo("34나5678")
                .vehicleType(VehicleType.VT05)
                .homeFacilityId(hubB.getFacilityId())
                .registeredAt(yesterdayMorning)
                .build());

        policyId = insertPolicy(controlAdmin.getUserId(), now.minusDays(30));

        validDisinfectionId = insertDisinfection(vehicleA.getVehicleId(), "12가3456", hubA.getFacilityId(),
                todayMorning, now.plusHours(12), "CERT-2026-0001", todayMorning, "홍길동", "01099998888",
                "홍성농장", "홍성도축장");
        expiredDisinfectionId = insertDisinfection(vehicleB.getVehicleId(), "34나5678", hubB.getFacilityId(),
                yesterdayMorning, yesterdayMorning.plusHours(6), "CERT-2026-0002", yesterdayMorning,
                "김기사", "01055556666", "천안농장", "천안사료공장");
        unissuedDisinfectionId = insertDisinfection(vehicleA.getVehicleId(), "12가3456", hubA.getFacilityId(),
                yesterdayMorning, yesterdayMorning.plusHours(12), null, null, "홍길동", "01099998888",
                null, null);

        long rec1 = insertRecognition(hubA.getFacilityId(), todayMorning, "12가3456", "SUCCESS");
        fulfilledEntryAId = insertEntry(rec1, hubA.getFacilityId(), vehicleA.getVehicleId(), "12가3456",
                todayMorning, "IN", "FULFILLED", "DISINFECT_OK", null, "ENTERED", "NONE", null);
        // 방문(entry_id)에 직접 연결된 발급 필증 검증
        linkIssuedDisinfection(fulfilledEntryAId, validDisinfectionId, "VT01");

        long rec2 = insertRecognition(hubA.getFacilityId(), todayMorning.plusMinutes(10), "12가3456", "SUCCESS");
        violationEntryAId = insertEntry(rec2, hubA.getFacilityId(), vehicleA.getVehicleId(), "12가3456",
                todayMorning.plusMinutes(10), "IN", "UNFULFILLED", "NO_RECORD", null, "WAITING", "PENDING", null);

        long rec3 = insertRecognition(hubB.getFacilityId(), todayMorning.plusMinutes(20), "34나5678", "SUCCESS");
        violationEntryBId = insertEntry(rec3, hubB.getFacilityId(), vehicleB.getVehicleId(), "34나5678",
                todayMorning.plusMinutes(20), "IN", "UNFULFILLED", "EXPIRED", expiredDisinfectionId,
                "NOT_ENTERED", "PENDING", null);

        long rec4 = insertRecognition(checkpointA.getFacilityId(), yesterdayMorning, "12가3456", "SUCCESS");
        insertEntry(rec4, checkpointA.getFacilityId(), vehicleA.getVehicleId(), "12가3456",
                yesterdayMorning, "PASS", "FULFILLED", "DISINFECT_OK", validDisinfectionId, "ENTERED", "NONE", null);

        // GPS (vehicleA: recent MOCK -> SUSPECTED; vehicleB: stale MOCK + recent DEVICE -> SUSPECTED)
        jdbc.update("""
                INSERT INTO driver_travel_plan (vehicle_id, driver_id, route_from, route_to, started_at)
                VALUES (:a, :driver, '합성 출발지', '합성 목적지', :at),
                       (:b, :driver, '합성 출발지', '합성 목적지', :at)
                """, new MapSqlParameterSource("a", vehicleA.getVehicleId()).addValue("b", vehicleB.getVehicleId())
                .addValue("driver", driver.getUserId()).addValue("at", now.minusHours(3)));
        insertGpsTrack(vehicleA.getVehicleId(), "36.601300", "126.660800", now.minusMinutes(20), now.minusMinutes(20),
                "45.50", "MOCK");
        insertGpsTrack(vehicleA.getVehicleId(), "36.620000", "126.670000", now.minusMinutes(5), now.minusMinutes(5),
                "60.00", "MOCK");
        insertGpsTrack(vehicleB.getVehicleId(), "36.815100", "127.113900", now.minusHours(2), now.minusHours(2),
                "0.00", "MOCK");
        insertGpsTrack(vehicleB.getVehicleId(), "36.820000", "127.120000", now.minusMinutes(1), now.minusMinutes(1),
                "70.00", "DEVICE");

        globalNotifId = insertNotification(null, "REPORT", "INFO", "전체 리포트", "일일 리포트 생성", "REPORT", 1L,
                now.minusMinutes(30));
        hubANotifId = insertNotification(hubA.getFacilityId(), "VIOLATION", "CRITICAL", "홍성 미이행 탐지",
                "미이행 차량 진입", "VIOLATION", violationEntryAId, now.minusMinutes(10));
        hubBNotifId = insertNotification(hubB.getFacilityId(), "VIOLATION", "WARNING", "천안 미이행 탐지",
                "만료 차량 진입", "VIOLATION", violationEntryBId, now.minusMinutes(5));
    }

    @AfterEach
    void tearDown() {
        cleanTables();
    }

    @Test
    void violationsListDetailActionsAndTransitionGuardsWork() throws Exception {
        // Unauthenticated -> 401
        mockMvc.perform(get("/api/biosecurity-violations"))
                .andExpect(status().isUnauthorized());

        // Driver -> 403
        mockMvc.perform(get("/api/biosecurity-violations").header(HttpHeaders.AUTHORIZATION, driverToken))
                .andExpect(status().isForbidden());

        long farmId = insertFarm();
        OffsetDateTime at = clock.now().minusMinutes(1);
        long recognition = insertRecognition(farmId, at, "12가3456", "SUCCESS");
        long farmViolation = insertEntry(recognition, farmId, vehicleA.getVehicleId(), "12가3456", at,
                "IN", "UNFULFILLED", "NO_RECORD", null, "ENTERED", "PENDING", null);
        markViolation(farmViolation, "NO_RECORD", at);
        MvcResult list = mockMvc.perform(get("/api/biosecurity-violations")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].violationId").value(farmViolation))
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(1)).andReturn();
        assertThat(readData(list).get("items").get(0).get("detectedAt").asString()).endsWith("+09:00");

        mockMvc.perform(get("/api/biosecurity-violations").header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty());
        mockMvc.perform(get("/api/biosecurity-violations").param("facilityId", String.valueOf(farmId))
                .header(HttpHeaders.AUTHORIZATION, hubAToken)).andExpect(status().isForbidden());
        mockMvc.perform(
                get("/api/biosecurity-violations/" + farmViolation).header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/biosecurity-violations/" + violationEntryAId)
                .header(HttpHeaders.AUTHORIZATION, controlToken)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/biosecurity-violations/" + violationEntryBId)
                .header(HttpHeaders.AUTHORIZATION, controlToken)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/biosecurity-violations/" + farmViolation)
                .header(HttpHeaders.AUTHORIZATION, controlToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.detectedReason").value("NO_RECORD"));

        String action = "/api/biosecurity-violations/" + farmViolation + "/actions";
        mockMvc.perform(post(action).header(HttpHeaders.AUTHORIZATION, controlToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"reviewStatus":"DONE","actionType":"REDISINFECT"}
                        """)).andExpect(status().isBadRequest());
        mockMvc.perform(post(action).header(HttpHeaders.AUTHORIZATION, hubAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"reviewStatus":"IN_PROGRESS","actionType":"REDISINFECT"}
                        """)).andExpect(status().isForbidden());
        mockMvc.perform(post(action).header(HttpHeaders.AUTHORIZATION, controlToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"reviewStatus":"IN_PROGRESS","actionType":"REDISINFECT"}
                        """)).andExpect(status().isCreated());
        mockMvc.perform(post(action).header(HttpHeaders.AUTHORIZATION, controlToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"reviewStatus":"DONE","reviewResult":"VIOLATION","actionType":"OTHER"}
                        """)).andExpect(status().isCreated()).andExpect(jsonPath("$.data.reviewStatus").value("DONE"));
        mockMvc.perform(get("/api/biosecurity-violations/" + farmViolation)
                .header(HttpHeaders.AUTHORIZATION, controlToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.actions.length()").value(2));
        mockMvc.perform(post(action).header(HttpHeaders.AUTHORIZATION, controlToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"reviewStatus":"IN_PROGRESS","actionType":"OTHER"}
                        """)).andExpect(status().isConflict());
    }

    @Test
    void notificationsScopePerUserReadAndIdempotencyWork() throws Exception {
        // COM-04: CONTROL_ADMIN sees all 3 notifications; HUB_ADMIN A sees only hubA notification
        mockMvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(3))
                .andExpect(jsonPath("$.data.items.length()").value(3));

        mockMvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(1))
                .andExpect(jsonPath("$.data.items[0].notificationId").value(hubANotifId))
                .andExpect(jsonPath("$.data.items[0].isRead").value(false));

        // Cross-facility / global notification read forbidden for HUB_ADMIN A
        mockMvc.perform(patch("/api/notifications/" + hubBNotifId + "/read")
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/notifications/" + globalNotifId + "/read")
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isForbidden());

        // COM-05: Idempotent read twice by HUB_ADMIN A
        mockMvc.perform(patch("/api/notifications/" + hubANotifId + "/read")
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isNoContent());
        mockMvc.perform(patch("/api/notifications/" + hubANotifId + "/read")
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isNoContent());

        // HUB_ADMIN A now has 0 unread, but CONTROL_ADMIN still has 3 unread (per-user read!)
        mockMvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(0))
                .andExpect(jsonPath("$.data.items[0].isRead").value(true));

        mockMvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(3));

        // read-all for CONTROL_ADMIN
        mockMvc.perform(patch("/api/notifications/read-all").header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/notifications")
                .param("unreadOnly", "true")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(0))
                .andExpect(jsonPath("$.data.items.length()").value(0));
    }

    @Test
    void notificationListCursorIncludesOlderNotificationsOutsideFirstPage() throws Exception {
        long olderId = insertNotification(hubA.getFacilityId(), "REPORT", "INFO", "과거 보고서", "테스트 알림",
                null, null, clock.now().minusDays(1));
        long otherFacilityId = insertNotification(hubB.getFacilityId(), "REPORT", "INFO", "다른 시설 보고서",
                "테스트 알림", null, null, clock.now().minusDays(2));

        // 첫 페이지에는 발생 시각이 최신인 항목만 보여도 연결 기준 ID는 전체 권한 범위를 반영한다.
        mockMvc.perform(get("/api/notifications").param("size", "1")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].notificationId").value(hubBNotifId))
                .andExpect(jsonPath("$.data.latestNotificationId").value(otherFacilityId));

        mockMvc.perform(get("/api/notifications").param("size", "1")
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].notificationId").value(hubANotifId))
                .andExpect(jsonPath("$.data.latestNotificationId").value(olderId));

        MvcResult stream = mockMvc.perform(get("/api/notifications/stream")
                .header(HttpHeaders.AUTHORIZATION, controlToken)
                .header("Last-Event-ID", String.valueOf(otherFacilityId))
                .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isOk())
                .andExpect(request().asyncStarted())
                .andReturn();

        assertThat(stream.getResponse().getContentAsString())
                .contains("event:connected")
                .doesNotContain("event:notification");
    }

    @Test
    void notificationSseStreamEnforcesScopeAndReplaysMissedEventsFromLastEventId() throws Exception {
        // 미인증 및 운전자 역할은 SSE 구독 불가
        mockMvc.perform(get("/api/notifications/stream")
                .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        mockMvc.perform(get("/api/notifications/stream")
                .header(HttpHeaders.AUTHORIZATION, driverToken)
                .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        // CONTROL_ADMIN이 globalNotifId 이후를 요청하면 hubA, hubB 알림이 모두 재전송된다.
        MvcResult controlStream = mockMvc.perform(get("/api/notifications/stream")
                .header(HttpHeaders.AUTHORIZATION, controlToken)
                .header("Last-Event-ID", String.valueOf(globalNotifId))
                .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(request().asyncStarted())
                .andExpect(status().isOk())
                .andExpect(header().string("X-Accel-Buffering", "no"))
                .andReturn();

        String controlBody = controlStream.getResponse().getContentAsString();
        assertThat(controlBody)
                .contains("event:connected")
                .contains("id:" + hubANotifId)
                .contains("id:" + hubBNotifId);

        // HUB_ADMIN A가 globalNotifId 이후를 요청하면 담당 시설(hubA) 알림만 재전송된다(BE-02).
        MvcResult hubStream = mockMvc.perform(get("/api/notifications/stream")
                .header(HttpHeaders.AUTHORIZATION, hubAToken)
                .header("Last-Event-ID", String.valueOf(globalNotifId))
                .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(request().asyncStarted())
                .andExpect(status().isOk())
                .andReturn();

        String hubBody = hubStream.getResponse().getContentAsString();
        assertThat(hubBody)
                .contains("event:connected")
                .contains("id:" + hubANotifId)
                .doesNotContain("id:" + hubBNotifId);
    }

    @Test
    void streamsCommittedGpsUpdatesOnlyToControlAdmins() throws Exception {
        mockMvc.perform(get(GPS_STREAM).accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(GPS_STREAM).accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_PROBLEM_JSON)
                .header(HttpHeaders.AUTHORIZATION, hubAToken)).andExpect(status().isForbidden());
        MvcResult stream = mockMvc.perform(get(GPS_STREAM).accept(MediaType.TEXT_EVENT_STREAM)
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(request().asyncStarted())
                .andExpect(header().string("X-Accel-Buffering", "no")).andReturn();
        try {
            assertThat(stream.getResponse().getContentAsString()).contains("event:connected");
            String payload = """
                    {"vehicleId":%d,"latitude":36.75,"longitude":126.85,"recordedAt":"%s","speedKmh":62}
                    """.formatted(vehicleA.getVehicleId(), clock.now().minusSeconds(1));
            var sample = post("/internal/gps-tracks").header("X-GPS-API-Key", "synthetic-gps-stream-test-key")
                    .contentType(MediaType.APPLICATION_JSON).content(payload);
            mockMvc.perform(sample).andExpect(status().isCreated());
            String updated = stream.getResponse().getContentAsString();
            assertThat(updated).contains("event:gps-updated", "\"vehicleId\":" + vehicleA.getVehicleId());

            mockMvc.perform(get("/api/admin/gps/realtime/" + vehicleA.getVehicleId())
                    .header(HttpHeaders.AUTHORIZATION, controlToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.latitude").value(36.75))
                    .andExpect(jsonPath("$.data.currentSpeedKmh").value(62.0));

            mockMvc.perform(sample).andExpect(status().isCreated());
            assertThat(stream.getResponse().getContentAsString()).isEqualTo(updated);
        } finally {
            stream.getRequest().getAsyncContext().complete();
        }
    }

    @Test
    void streamsAutomaticTripStartAndCorrectionOnlyToOwner() throws Exception {
        jdbc.update("DELETE FROM driver_travel_plan", new MapSqlParameterSource());
        String path = "/api/me/travel-plans/stream";
        UserAccount otherDriver = userAccountRepository.save(UserAccount.builder()
                .userName("합성 다른 운전자").role(UserRole.DRIVER).phone("01000001111").active(true).build());
        String otherToken = "Bearer " + jwtTokenProvider.issueAccessToken(otherDriver.getUserId(), UserRole.DRIVER);
        mockMvc.perform(get(path).accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(path).accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_PROBLEM_JSON)
                .header(HttpHeaders.AUTHORIZATION, controlToken)).andExpect(status().isForbidden());
        MvcResult ownerStream = mockMvc.perform(get(path).accept(MediaType.TEXT_EVENT_STREAM)
                .header(HttpHeaders.AUTHORIZATION, driverToken)).andExpect(status().isOk())
                .andExpect(request().asyncStarted()).andReturn();
        MvcResult otherStream = mockMvc.perform(get(path).accept(MediaType.TEXT_EVENT_STREAM)
                .header(HttpHeaders.AUTHORIZATION, otherToken)).andExpect(status().isOk())
                .andExpect(request().asyncStarted()).andReturn();
        try {
            assertThat(ownerStream.getResponse().getContentAsString()).contains("event:connected");
            // 번호판 인식 처리에서 호출하는 서비스가 새 운행을 커밋하면 소유자에게만 신호를 보낸다.
            OffsetDateTime attemptedAt = jdbc.queryForObject(
                    "SELECT attempted_at FROM vehicle_entry WHERE entry_id = :id",
                    new MapSqlParameterSource("id", fulfilledEntryAId), OffsetDateTime.class);
            driverTravelPlans.linkEntry(fulfilledEntryAId, vehicleA.getVehicleId(), attemptedAt, true);
            assertThat(ownerStream.getResponse().getContentAsString()).contains("event:travel-plan-changed");
            assertThat(otherStream.getResponse().getContentAsString()).doesNotContain("event:travel-plan-changed");
            mockMvc.perform(get("/api/me/travel-plans").header(HttpHeaders.AUTHORIZATION, driverToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[0].vehicleId").value(vehicleA.getVehicleId()));

            driverTravelPlans.unlinkEntry(fulfilledEntryAId, vehicleA.getVehicleId());
            mockMvc.perform(get("/api/me/travel-plans").header(HttpHeaders.AUTHORIZATION, driverToken))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
            assertThat(ownerStream.getResponse().getContentAsString().split("event:travel-plan-changed")).hasSize(3);
            assertThat(otherStream.getResponse().getContentAsString()).doesNotContain("event:travel-plan-changed");
        } finally {
            ownerStream.getRequest().getAsyncContext().complete();
            otherStream.getRequest().getAsyncContext().complete();
        }
    }

    @Test
    void adminVehiclesAndVisitsScopeMaskingAndDraftJoinWork() throws Exception {
        // ADM-02: CONTROL_ADMIN sees 2 vehicles; HUB_ADMIN A sees only vehicleA
        mockMvc.perform(get("/api/admin/vehicles").header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.totalCount").value(2))
                .andExpect(jsonPath("$.data.items.length()").value(2));

        mockMvc.perform(get("/api/admin/vehicles").header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.totalCount").value(1))
                .andExpect(jsonPath("$.data.items[0].vehicleId").value(vehicleA.getVehicleId()));

        // Invalid sort rejected
        mockMvc.perform(get("/api/admin/vehicles")
                .param("sort", "badField,desc")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isBadRequest());

        // ADM-03: Phone masked for both, ownerName masked for HUB_ADMIN only, cross-facility vehicleB -> 403
        mockMvc.perform(get("/api/admin/vehicles/" + vehicleA.getVehicleId())
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ownerName").value("홍길동"))
                .andExpect(jsonPath("$.data.maskedOwnerPhone").value("010-****-8888"))
                .andExpect(jsonPath("$.data.gpsEquipped").value(true));

        mockMvc.perform(get("/api/admin/vehicles/" + vehicleA.getVehicleId())
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ownerName").value("홍*동"))
                .andExpect(jsonPath("$.data.maskedOwnerPhone").value("010-****-8888"));

        mockMvc.perform(get("/api/admin/vehicles/" + vehicleB.getVehicleId())
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isForbidden());

        // ADM-04: Draft-linked certificate appears, HUB_ADMIN sees only hubA entries (not checkpointA!)
        mockMvc.perform(get("/api/admin/vehicles/" + vehicleA.getVehicleId() + "/visits")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(3));

        mockMvc.perform(get("/api/admin/vehicles/" + vehicleA.getVehicleId() + "/visits")
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(2))
                .andExpect(jsonPath("$.data.items[1].certificateNo").value("CERT-2026-0001"));

        // ADM-05: CONTROL_ADMIN only
        mockMvc.perform(get("/api/admin/visits").header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/visits")
                .param("disinfectionStatus", "CONFIRMED")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.todayCount").value(3))
                .andExpect(jsonPath("$.data.summary.cumulativeCount").value(4))
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].certificateId").value(validDisinfectionId))
                .andExpect(jsonPath("$.data.items[1].certificateId").value(validDisinfectionId));

        mockMvc.perform(get("/api/admin/visits")
                .param("disinfectionStatus", "UNCONFIRMED")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].certificateId").value(expiredDisinfectionId))
                .andExpect(jsonPath("$.data.items[1].certificateId").isEmpty());
    }

    @Test
    void vehicleRecentVisitsUseTheSameIssuedCertificateAsVisitList() throws Exception {
        String vehicleVisits = "/api/admin/vehicles/" + vehicleA.getVehicleId() + "/visits";
        mockMvc.perform(get(vehicleVisits).header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].entryId").value(violationEntryAId))
                .andExpect(jsonPath("$.data.items[0].certificateNo").isEmpty())
                .andExpect(jsonPath("$.data.items[2].certificateNo").value("CERT-2026-0001"));

        jdbc.update("UPDATE vehicle_entry SET disinfection_id = :certificateId WHERE entry_id = :entryId",
                new MapSqlParameterSource("certificateId", unissuedDisinfectionId)
                        .addValue("entryId", violationEntryAId));
        mockMvc.perform(get(vehicleVisits).header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].disinfectionId").isEmpty())
                .andExpect(jsonPath("$.data.items[0].certificateNo").isEmpty());

        // 진입 당시에는 기존 필증으로 판정했지만 같은 방문에서 새 소독필증을 발급할 수 있다.
        jdbc.update("""
                UPDATE vehicle_entry
                SET disinfection_id = :certificateId, judgment = 'FULFILLED', judgment_reason = 'DISINFECT_OK'
                WHERE entry_id = :entryId
                """, new MapSqlParameterSource("certificateId", validDisinfectionId)
                .addValue("entryId", violationEntryAId));
        OffsetDateTime completedAt = clock.startOfDay(clock.today()).plusHours(10);
        long newCertificateId = insertDisinfection(vehicleA.getVehicleId(), vehicleA.getPlateNo(),
                hubA.getFacilityId(), completedAt, completedAt.plusHours(24), "CERT-NEW-VISIT", completedAt,
                null, null, null, null);
        linkIssuedDisinfection(violationEntryAId, newCertificateId, "VT01");

        mockMvc.perform(get(vehicleVisits).header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].entryId").value(violationEntryAId))
                .andExpect(jsonPath("$.data.items[0].disinfectionId").value(newCertificateId))
                .andExpect(jsonPath("$.data.items[0].certificateNo").value("CERT-NEW-VISIT"))
                .andExpect(jsonPath("$.data.items[1].certificateNo").value("CERT-2026-0001"))
                .andExpect(jsonPath("$.data.items[2].certificateNo").value("CERT-2026-0001"));

        mockMvc.perform(get("/api/admin/visits").param("plateNumber", vehicleA.getPlateNo())
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].entryId").value(violationEntryAId))
                .andExpect(jsonPath("$.data.items[0].certificateId").value(newCertificateId));
    }

    @Test
    void confirmsVisitAfterIssuingCertificateInListsSummariesAndFilters() throws Exception {
        mockMvc.perform(get("/api/hub/visits").param("disinfectionStatus", "UNCONFIRMED")
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.confirmedCount").value(1))
                .andExpect(jsonPath("$.data.summary.unconfirmedCount").value(1))
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].entryId").value(violationEntryAId))
                .andExpect(jsonPath("$.data.items[0].disinfectionStatus").value("UNCONFIRMED"));

        OffsetDateTime completedAt = clock.startOfDay(clock.today()).plusHours(10);
        long certificateId = insertDisinfection(vehicleA.getVehicleId(), "12가3456", hubA.getFacilityId(),
                completedAt, completedAt.plusHours(24), "CERT-NEW-VISIT", completedAt, null, null, null, null);
        linkIssuedDisinfection(violationEntryAId, certificateId, "VT01");

        mockMvc.perform(get("/api/hub/visits").header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.todayCount").value(2))
                .andExpect(jsonPath("$.data.summary.confirmedCount").value(2))
                .andExpect(jsonPath("$.data.summary.unconfirmedCount").value(0))
                .andExpect(jsonPath("$.data.items[0].entryId").value(violationEntryAId))
                .andExpect(jsonPath("$.data.items[0].disinfectionStatus").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.items[0].certificateId").value(certificateId));

        mockMvc.perform(get("/api/hub/visits").param("disinfectionStatus", "CONFIRMED")
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(2))
                .andExpect(jsonPath("$.data.items[0].entryId").value(violationEntryAId));

        mockMvc.perform(get("/api/hub/visits").param("disinfectionStatus", "UNCONFIRMED")
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(0))
                .andExpect(jsonPath("$.data.items").isEmpty());

        mockMvc.perform(get("/api/admin/visits").param("disinfectionStatus", "CONFIRMED").param("size", "1")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.confirmedCount").value(2))
                .andExpect(jsonPath("$.data.summary.confirmedDiff").value(1))
                .andExpect(jsonPath("$.data.summary.unconfirmedCount").value(1))
                .andExpect(jsonPath("$.data.summary.unconfirmedDiff").value(1))
                .andExpect(jsonPath("$.data.summary.cumulativeCount").value(4))
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(3))
                .andExpect(jsonPath("$.data.pageInfo.totalPages").value(3))
                .andExpect(jsonPath("$.data.items[0].entryId").value(violationEntryAId))
                .andExpect(jsonPath("$.data.items[0].disinfectionStatus").value("CONFIRMED"));

        mockMvc.perform(get("/api/admin/visits").param("disinfectionStatus", "UNCONFIRMED")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].entryId").value(violationEntryBId))
                .andExpect(jsonPath("$.data.items[0].disinfectionStatus").value("UNCONFIRMED"))
                .andExpect(jsonPath("$.data.items[0].certificateId").value(expiredDisinfectionId));
    }

    @Test
    void excludesUnrecognizedPlatesFromListsAndStatisticsButRetainsRecognitionErrors() throws Exception {
        long facilityId = hubA.getFacilityId();
        OffsetDateTime at = clock.startOfDay(clock.today()).plusHours(9).plusMinutes(30);
        String lowConfidencePlate = "00가0000";
        String correctedPlate = "01가0000";
        String unregisteredPlate = "02가0000";

        long corrected = insertRecognition(facilityId, at, null, "FAIL");
        jdbc.update("""
                UPDATE plate_recognition
                SET corrected_plate = :plate, corrected_by = :user, corrected_at = :at
                WHERE recognition_id = :id
                """, new MapSqlParameterSource("plate", correctedPlate)
                .addValue("user", hubAdminA.getUserId()).addValue("at", at, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("id", corrected));
        insertEntry(corrected, facilityId, null, correctedPlate, at, "IN", "NEEDS_CHECK", "UNREGISTERED",
                null, "WAITING", "PENDING", null);

        long unregistered = insertRecognition(facilityId, at.plusMinutes(1), unregisteredPlate, "SUCCESS");
        insertEntry(unregistered, facilityId, null, unregisteredPlate, at.plusMinutes(1), "IN", "NEEDS_CHECK",
                "UNREGISTERED", null, "WAITING", "PENDING", null);

        long lowConfidence = insertRecognition(facilityId, at.plusMinutes(2), lowConfidencePlate, "LOW_CONFIDENCE");
        long lowConfidenceEntry = insertEntry(lowConfidence, facilityId, null, null, at.plusMinutes(2), "IN",
                "NEEDS_CHECK", "RECOGNITION_FAIL", null, "WAITING", "PENDING", null);
        // 같은 번호의 필증이 존재해도 판정에 사용하지 않은 OCR 원문으로 필증을 연결하면 안 된다.
        insertDisinfection(null, lowConfidencePlate, facilityId, at.minusHours(1), at.plusDays(1),
                "CERT-SYNTHETIC-OCR", at.minusHours(1), null, null, null, null);

        long unrecognized = insertRecognition(facilityId, at.plusMinutes(3), null, "FAIL");
        insertEntry(unrecognized, facilityId, null, null, at.plusMinutes(3), "IN", "NEEDS_CHECK",
                "RECOGNITION_FAIL", null, "WAITING", "PENDING", null);
        long checkpointId = checkpointA.getFacilityId();
        long checkpointUnrecognized = insertRecognition(checkpointId, at, null, "FAIL");
        insertEntry(checkpointUnrecognized, checkpointId, null, null, at, "IN", "NEEDS_CHECK",
                "RECOGNITION_FAIL", null, "WAITING", "PENDING", null);

        mockMvc.perform(get("/api/admin/visits").param("size", "1")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.todayCount").value(6))
                .andExpect(jsonPath("$.data.summary.cumulativeCount").value(7))
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(7))
                .andExpect(jsonPath("$.data.items[0].entryId").value(lowConfidenceEntry))
                .andExpect(jsonPath("$.data.items[0].plateNumber").value(lowConfidencePlate));

        mockMvc.perform(get("/api/hub/visits").param("sort", "plateNumber,asc")
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(5))
                .andExpect(jsonPath("$.data.summary.todayCount").value(5))
                .andExpect(jsonPath("$.data.items[0].plateNumber").value(lowConfidencePlate))
                .andExpect(jsonPath("$.data.items[1].plateNumber").value(correctedPlate))
                .andExpect(jsonPath("$.data.items[2].plateNumber").value(unregisteredPlate));

        mockMvc.perform(get("/api/admin/visits").param("plateNumber", lowConfidencePlate)
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].entryId").value(lowConfidenceEntry));

        mockMvc.perform(get("/api/biosecurity-violations").param("violationType", "RECOGNITION_FAIL")
                .header(HttpHeaders.AUTHORIZATION, controlToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(0));
        mockMvc.perform(get("/api/biosecurity-violations/{id}", lowConfidenceEntry)
                .header(HttpHeaders.AUTHORIZATION, controlToken)).andExpect(status().isNotFound());

        mockMvc.perform(get("/api/admin/biosecurity-statistics").header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpi.entryCount").value(7))
                .andExpect(jsonPath("$.data.complianceBreakdown.totalCount").value(7))
                .andExpect(jsonPath("$.data.periodTrend[6].entryCount").value(6))
                .andExpect(jsonPath("$.data.regionStats[0].entryCount").value(6));

        mockMvc.perform(get("/api/admin/dashboard").header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpi.todayEntryCount").value(6))
                .andExpect(jsonPath("$.data.statisticsTrend[6].entryCount").value(6))
                .andExpect(jsonPath("$.data.recentEntries.length()").value(7))
                .andExpect(jsonPath("$.data.recentEntries[0].plateNumber").value(lowConfidencePlate));

        mockMvc.perform(get("/api/hub/dashboard").header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpi.todayEntries").value(5))
                .andExpect(jsonPath("$.data.hourlyTrend[9].entryCount").value(5))
                .andExpect(jsonPath("$.data.recentViolations").isEmpty());

        mockMvc.perform(get("/api/admin/biosecurity-violations/summary")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpi.todayDetectedCount").value(0))
                .andExpect(jsonPath("$.data.byType.length()").value(2));

        mockMvc.perform(get("/api/hub/biosecurity-violations/summary").header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpi.suspectedCount").value(0))
                .andExpect(jsonPath("$.data.dailyTrend[6].count").value(0));

        mockMvc.perform(get("/api/admin/facilities").param("facilityType", "CHECKPOINT")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.todayProcessedCount").value(0))
                .andExpect(jsonPath("$.data.items[0].todayCount").value(0));

        mockMvc.perform(get("/api/hub/plate-events").param("since", clock.startOfDay(clock.today()).toString())
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.events.length()").value(6))
                .andExpect(jsonPath("$.data.events[4].recognitionId").value(lowConfidence))
                .andExpect(jsonPath("$.data.events[5].recognitionId").value(unrecognized))
                .andExpect(jsonPath("$.data.events[5].recognitionStatus").value("FAIL"));

        mockMvc.perform(get("/api/hub/plate-recognitions/{id}", unrecognized)
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.result").value("FAIL"));
    }

    @Test
    void displaysAndSearchesCorrectedPlateAcrossEntryQueries() throws Exception {
        long facilityId = hubA.getFacilityId();
        OffsetDateTime at = clock.startOfDay(clock.today()).plusHours(10);
        String originalPlate = "03가0000";
        String correctedPlate = "04가0000";
        long recognition = insertRecognition(facilityId, at, originalPlate, "SUCCESS");
        // 기존 출입 데이터에 원본 번호가 남아 있어도 저장된 정정값을 우선 표시한다.
        long entryId = insertEntry(recognition, facilityId, null, originalPlate, at, "IN", "NEEDS_CHECK",
                "UNREGISTERED", null, "WAITING", "PENDING", null);
        jdbc.update("""
                UPDATE plate_recognition
                SET corrected_plate = :plate, corrected_by = :user, corrected_at = :at
                WHERE recognition_id = :id
                """, new MapSqlParameterSource("plate", correctedPlate)
                .addValue("user", hubAdminA.getUserId()).addValue("at", at, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("id", recognition));

        mockMvc.perform(get("/api/admin/visits").param("plateNumber", correctedPlate)
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].plateNumber").value(correctedPlate));
        mockMvc.perform(get("/api/admin/visits").param("plateNumber", originalPlate)
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(0));
        mockMvc.perform(get("/api/hub/visits").header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].plateNumber").value(correctedPlate));
        mockMvc.perform(get("/api/admin/dashboard").header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recentEntries[0].plateNumber").value(correctedPlate));
        mockMvc.perform(get("/api/hub/dashboard").header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.recentViolations").isEmpty());
        long farmId = insertFarm();
        long farmRecognition = insertRecognition(farmId, at, originalPlate, "SUCCESS");
        jdbc.update("UPDATE plate_recognition SET corrected_plate = :plate, corrected_by = :user, corrected_at = :at "
                + "WHERE recognition_id = :id",
                new MapSqlParameterSource("plate", correctedPlate)
                        .addValue("user", controlAdmin.getUserId()).addValue("at", at).addValue("id", farmRecognition));
        long farmEntry = insertEntry(farmRecognition, farmId, null, originalPlate, at, "IN", "NEEDS_CHECK",
                "UNREGISTERED", null, "ENTERED", "PENDING", null);
        markViolation(farmEntry, "UNREGISTERED", at);
        mockMvc.perform(get("/api/biosecurity-violations").param("plateNumber", correctedPlate)
                .header(HttpHeaders.AUTHORIZATION, controlToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].plateNumber").value(correctedPlate));
        mockMvc.perform(get("/api/biosecurity-violations/{id}", farmEntry)
                .header(HttpHeaders.AUTHORIZATION, controlToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.plateNumber").value(correctedPlate));
    }

    @Test
    void hubEndpointsEnforceFacilityScopeAndReturnAggregates() throws Exception {
        // HUB-01
        mockMvc.perform(get("/api/hub/dashboard").header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpi.todayEntries").value(2))
                .andExpect(jsonPath("$.data.kpi.todayCertificates").value(1))
                .andExpect(jsonPath("$.data.hourlyTrend.length()").value(24))
                .andExpect(jsonPath("$.data.equipmentSummary.totalCount").value(0));

        mockMvc.perform(get("/api/hub/dashboard")
                .param("facilityId", String.valueOf(hubB.getFacilityId()))
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isForbidden());

        // HUB-11
        mockMvc.perform(get("/api/hub/visits").header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.todayCount").value(2))
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].certificateId").isEmpty())
                .andExpect(jsonPath("$.data.items[1].certificateId").value(validDisinfectionId));

        mockMvc.perform(get("/api/hub/visits")
                .param("facilityId", String.valueOf(hubB.getFacilityId()))
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isForbidden());

        // HUB-16
        mockMvc.perform(get("/api/hub/biosecurity-violations/summary")
                .param("days", "7")
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpi.liveEnteringCount").value(1))
                .andExpect(jsonPath("$.data.kpi.facilityStatus").value("NORMAL"))
                .andExpect(jsonPath("$.data.facilityDevices.length()").value(0))
                .andExpect(jsonPath("$.data.dailyTrend.length()").value(7));
    }

    @Test
    void remainingAdminEndpointsWorkForControlAdminAndRejectHubAdmin() throws Exception {
        // HUB_ADMIN rejected on ADM-01 and ADM-06~14
        mockMvc.perform(get("/api/admin/dashboard").header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/gps/realtime").header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/facilities").header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/biosecurity-violations/summary").header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/biosecurity-statistics").header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isForbidden());

        // ADM-01
        mockMvc.perform(get("/api/admin/dashboard")
                .param("statsPeriod", "7D")
                .param("statsMetric", "ENTRIES")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpi.registeredVehicleCount").value(2))
                .andExpect(jsonPath("$.data.facilityOperationSummary.totalCount").value(4))
                .andExpect(jsonPath("$.data.facilityOperationSummary.normalCount").value(3))
                .andExpect(jsonPath("$.data.facilityOperationSummary.stoppedCount").value(1))
                .andExpect(jsonPath("$.data.statisticsTrend.length()").value(7))
                .andExpect(jsonPath("$.data.gpsTrend.length()").value(7));

        // ADM-06: vehicleA(recent MOCK) and vehicleB(recent DEVICE) are both RECEIVING + SUSPECTED
        mockMvc.perform(get("/api/admin/gps/realtime").header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpi.receivingCount").value(2))
                .andExpect(jsonPath("$.data.kpi.suspectedCount").value(0))
                .andExpect(jsonPath("$.data.kpi.noSignalCount").value(0))
                .andExpect(jsonPath("$.data.kpi.diffs.receivingCount").value(2))
                .andExpect(jsonPath("$.data.items.length()").value(2));

        // ADM-07: MOCK + DEVICE 모두 최신 기록과 속도 추이에 포함
        mockMvc.perform(get("/api/admin/gps/realtime/" + vehicleA.getVehicleId())
                .param("hours", "3")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.drivingStatus").value("DRIVING"))
                .andExpect(jsonPath("$.data.gpsStatus").value("RECEIVING"))
                .andExpect(jsonPath("$.data.latitude").value(36.62))
                .andExpect(jsonPath("$.data.longitude").value(126.67))
                .andExpect(jsonPath("$.data.speedTrend.length()").value(2));

        mockMvc.perform(get("/api/admin/gps/realtime/" + vehicleB.getVehicleId())
                .param("hours", "3")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.drivingStatus").value("DRIVING"))
                .andExpect(jsonPath("$.data.gpsStatus").value("RECEIVING"))
                .andExpect(jsonPath("$.data.latitude").value(36.82))
                .andExpect(jsonPath("$.data.longitude").value(127.12))
                .andExpect(jsonPath("$.data.currentSpeedKmh").value(70.0))
                .andExpect(jsonPath("$.data.speedTrend.length()").value(2));

        // ADM-08
        mockMvc.perform(get("/api/admin/vehicles/" + vehicleA.getVehicleId() + "/gps-tracks")
                .param("from", clock.startOfDay(clock.today()).minusHours(3).toString())
                .param("to", clock.startOfDay(clock.today().plusDays(1)).toString())
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.coordinates.length()").value(2))
                .andExpect(jsonPath("$.data.events.length()").value(2))
                .andExpect(jsonPath("$.data.summary.biosecurityStatus").value("NONE"));

        mockMvc.perform(get("/api/admin/vehicles/" + vehicleB.getVehicleId() + "/gps-tracks")
                .param("from", clock.startOfDay(clock.today()).minusHours(3).toString())
                .param("to", clock.startOfDay(clock.today().plusDays(1)).toString())
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.coordinates.length()").value(2));

        // ADM-09
        mockMvc.perform(get("/api/admin/facilities")
                .param("facilityType", "DISINFECTION_HUB")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.totalCount").value(3))
                .andExpect(jsonPath("$.data.summary.normalCount").value(2))
                .andExpect(jsonPath("$.data.summary.stoppedCount").value(1));

        // ADM-12: excludes unissuedDisinfectionId!

        mockMvc.perform(get("/api/admin/disinfection-certificates/" + validDisinfectionId)
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.certificateNo").value("CERT-2026-0001"))
                .andExpect(jsonPath("$.data.region").value("충남 홍성군"))
                .andExpect(jsonPath("$.data.maskedDriverName").value("홍*동"))
                .andExpect(jsonPath("$.data.maskedDriverPhone").value("010-****-8888"))
                .andExpect(jsonPath("$.data.status").value("VALID"));

        mockMvc.perform(get("/api/admin/disinfection-certificates/" + unissuedDisinfectionId)
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

        // ADM-13
        mockMvc.perform(get("/api/admin/biosecurity-violations/summary")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpi.todayDetectedCount").value(0))
                .andExpect(jsonPath("$.data.kpi.needsCheckCount").value(0))
                .andExpect(jsonPath("$.data.byType.length()").value(2));

        // ADM-14
        mockMvc.perform(get("/api/admin/biosecurity-statistics")
                .param("granularity", "DAILY")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpi.entryCount").value(4))
                .andExpect(jsonPath("$.data.kpi.certificateCount").value(2))
                .andExpect(jsonPath("$.data.periodTrend.length()").value(7))
                .andExpect(jsonPath("$.data.regionStats.length()").value(2));
    }

    private long insertFarm() {
        return jdbc.queryForObject("""
                INSERT INTO facility (facility_name, facility_type, facility_subtype, region)
                VALUES ('Test Farm', 'LIVESTOCK_FACILITY', 'FARM', 'Test Region') RETURNING facility_id
                """, new MapSqlParameterSource(), Long.class);
    }

    private void markViolation(long entryId, String type, OffsetDateTime at) {
        jdbc.update("""
                UPDATE vehicle_entry SET entry_result_at = :at, violation_type = :type, violation_detected_at = :at
                WHERE entry_id = :id
                """, new MapSqlParameterSource("id", entryId).addValue("type", type).addValue("at", at));
    }

    private void cleanTables() {
        jdbc.update("DELETE FROM driver_travel_plan", new MapSqlParameterSource());
        jdbc.update("DELETE FROM notification_read", new MapSqlParameterSource());
        jdbc.update("DELETE FROM notification", new MapSqlParameterSource());
        jdbc.update("DELETE FROM violation_action", new MapSqlParameterSource());
        jdbc.update("DELETE FROM gps_track", new MapSqlParameterSource());
        jdbc.update("DELETE FROM certificate_reprint", new MapSqlParameterSource());
        jdbc.update("UPDATE disinfection SET entry_id = NULL", new MapSqlParameterSource());
        jdbc.update("DELETE FROM vehicle_entry", new MapSqlParameterSource());
        jdbc.update("DELETE FROM disinfection", new MapSqlParameterSource());
        jdbc.update("DELETE FROM plate_recognition", new MapSqlParameterSource());
        jdbc.update("DELETE FROM judgment_policy", new MapSqlParameterSource());
        vehicleRepository.deleteAll();
        jdbc.update("DELETE FROM refresh_token", new MapSqlParameterSource());
        jdbc.update("DELETE FROM password_reset_token", new MapSqlParameterSource());
        jdbc.update("DELETE FROM driver_identity_request", new MapSqlParameterSource());
        userAccountRepository.deleteAll();
        facilityRepository.deleteAll();
    }

    private long insertPolicy(long createdBy, OffsetDateTime effectiveFrom) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("effectiveFrom", effectiveFrom, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("createdBy", createdBy);
        return jdbc.queryForObject("""
                INSERT INTO judgment_policy (
                    disinfect_valid_hours, redisinfect_window_hours, min_detection_confidence, min_ocr_confidence,
                    duplicate_window_sec, effective_from, created_by
                ) VALUES (24, 12, 0.5000, 0.8500, 60, :effectiveFrom, :createdBy)
                RETURNING policy_id
                """, params, Long.class);
    }

    private long insertRecognition(long facilityId, OffsetDateTime recognizedAt, String plate, String result) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("facilityId", facilityId)
                .addValue("recognizedAt", recognizedAt, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("plate", plate, Types.VARCHAR)
                .addValue("result", result);
        return jdbc.queryForObject("""
                INSERT INTO plate_recognition (facility_id, recognized_at, recognized_plate,
                    detection_confidence, ocr_confidence, result)
                VALUES (:facilityId, :recognizedAt, :plate, 0.9800, 0.9800, :result)
                RETURNING recognition_id
                """, params, Long.class);
    }

    private long insertDisinfection(Long vehicleId, String plateNo, long facilityId, OffsetDateTime completedAt,
            OffsetDateTime validUntil, String certificateNo, OffsetDateTime certificateAt, String driverName,
            String driverPhone, String routeFrom, String routeTo) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("vehicleId", vehicleId, Types.BIGINT)
                .addValue("plateNo", plateNo)
                .addValue("facilityId", facilityId)
                .addValue("completedAt", completedAt, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("validUntil", validUntil, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("certificateNo", certificateNo, Types.VARCHAR)
                .addValue("certificateAt", certificateAt, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("driverName", driverName, Types.VARCHAR)
                .addValue("driverPhone", driverPhone, Types.VARCHAR)
                .addValue("routeFrom", routeFrom, Types.VARCHAR)
                .addValue("routeTo", routeTo, Types.VARCHAR);
        return jdbc.queryForObject("""
                INSERT INTO disinfection (
                    vehicle_id, plate_no, facility_id, completed_at, valid_until,
                    certificate_no, certificate_at, driver_name, driver_phone, route_from, route_to
                ) VALUES (
                    :vehicleId, :plateNo, :facilityId, :completedAt, :validUntil,
                    :certificateNo, :certificateAt, :driverName, :driverPhone, :routeFrom, :routeTo
                )
                RETURNING disinfection_id
                """, params, Long.class);
    }

    private long insertEntry(long recognitionId, long facilityId, Long vehicleId, String plateNo,
            OffsetDateTime attemptedAt, String direction, String judgment, String reason, Long disinfectionId,
            String entryResult, String reviewStatus, String reviewResult) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("recognitionId", recognitionId)
                .addValue("facilityId", facilityId)
                .addValue("vehicleId", vehicleId, Types.BIGINT)
                .addValue("plateNo", plateNo, Types.VARCHAR)
                .addValue("attemptedAt", attemptedAt, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("direction", direction)
                .addValue("judgment", judgment)
                .addValue("reason", reason)
                .addValue("disinfectionId", disinfectionId, Types.BIGINT)
                .addValue("policyId", policyId)
                .addValue("entryResult", entryResult)
                .addValue("reviewStatus", reviewStatus)
                .addValue("reviewResult", reviewResult, Types.VARCHAR);
        return jdbc.queryForObject("""
                INSERT INTO vehicle_entry (
                    recognition_id, facility_id, vehicle_id, plate_no, attempted_at, entry_direction,
                    judgment, judgment_reason, disinfection_id, judged_at, policy_id,
                    entry_result, review_status, review_result
                ) VALUES (
                    :recognitionId, :facilityId, :vehicleId, :plateNo, :attemptedAt, :direction,
                    :judgment, :reason, :disinfectionId, :attemptedAt, :policyId,
                    :entryResult, :reviewStatus, :reviewResult
                )
                RETURNING entry_id
                """, params, Long.class);
    }

    private void linkIssuedDisinfection(long entryId, long disinfectionId, String vehicleType) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("entryId", entryId)
                .addValue("disinfectionId", disinfectionId)
                .addValue("vehicleType", vehicleType);
        jdbc.update("""
                UPDATE disinfection
                SET entry_id = :entryId, vehicle_type = :vehicleType
                WHERE disinfection_id = :disinfectionId
                """, params);
    }

    private void insertGpsTrack(long vehicleId, String lat, String lon, OffsetDateTime recordedAt,
            OffsetDateTime receivedAt, String speedKmh, String source) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("vehicleId", vehicleId)
                .addValue("lat", new BigDecimal(lat))
                .addValue("lon", new BigDecimal(lon))
                .addValue("recordedAt", recordedAt, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("receivedAt", receivedAt, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("speedKmh", new BigDecimal(speedKmh))
                .addValue("source", source);
        jdbc.update("""
                INSERT INTO gps_track (vehicle_id, latitude, longitude, recorded_at, received_at, speed_kmh, source)
                VALUES (:vehicleId, :lat, :lon, :recordedAt, :receivedAt, :speedKmh, :source)
                """, params);
    }

    private long insertNotification(Long facilityId, String category, String severity, String title, String message,
            String targetType, Long targetId, OffsetDateTime createdAt) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("facilityId", facilityId, Types.BIGINT)
                .addValue("category", category)
                .addValue("severity", severity)
                .addValue("title", title)
                .addValue("message", message)
                .addValue("targetType", targetType, Types.VARCHAR)
                .addValue("targetId", targetId, Types.BIGINT)
                .addValue("createdAt", createdAt, Types.TIMESTAMP_WITH_TIMEZONE);
        return jdbc.queryForObject("""
                INSERT INTO notification (
                    facility_id, category, severity, title, message, target_type, target_id, created_at
                ) VALUES (
                    :facilityId, :category, :severity, :title, :message, :targetType, :targetId, :createdAt
                )
                RETURNING notification_id
                """, params, Long.class);
    }

    private JsonNode readData(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
    }
}
