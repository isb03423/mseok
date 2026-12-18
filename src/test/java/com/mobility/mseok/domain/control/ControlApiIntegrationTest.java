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
        // visit_disinfection_draft 경유 발급 필증 연결 검증
        insertDraft(fulfilledEntryAId, "홍길동", "01099998888", "VT01", validDisinfectionId);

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

        // COM-01: HUB_ADMIN A sees only hub A violations
        MvcResult hubList = mockMvc.perform(get("/api/biosecurity-violations")
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].violationId").value(violationEntryAId))
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(1))
                .andReturn();
        // KST +09:00 check
        String detectedAt = readData(hubList).get("items").get(0).get("detectedAt").asString();
        assertThat(detectedAt).endsWith("+09:00");

        mockMvc.perform(get("/api/biosecurity-violations")
                .header(HttpHeaders.AUTHORIZATION, hubBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].violationId").value(violationEntryBId));

        // Cross-facility query by HUB_ADMIN A -> 403
        mockMvc.perform(get("/api/biosecurity-violations")
                .param("facilityId", String.valueOf(hubB.getFacilityId()))
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isForbidden());

        // COM-02: Detail works for own facility, 403 for cross-facility, 404 for fulfilled entry
        mockMvc.perform(get("/api/biosecurity-violations/" + violationEntryAId)
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.violationId").value(violationEntryAId))
                .andExpect(jsonPath("$.data.registered").value(true))
                .andExpect(jsonPath("$.data.certificateStatus").value("VALID"));

        mockMvc.perform(get("/api/biosecurity-violations/" + violationEntryBId)
                .header(HttpHeaders.AUTHORIZATION, hubAToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/biosecurity-violations/" + fulfilledEntryAId)
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));

        // COM-03: Validation error when DONE without reviewResult
        mockMvc.perform(post("/api/biosecurity-violations/" + violationEntryAId + "/actions")
                .header(HttpHeaders.AUTHORIZATION, hubAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reviewStatus\":\"DONE\",\"actionType\":\"REDISINFECT\",\"note\":\"확인\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"));

        // COM-03: PENDING -> IN_PROGRESS -> DONE (append-only actions)
        mockMvc.perform(post("/api/biosecurity-violations/" + violationEntryAId + "/actions")
                .header(HttpHeaders.AUTHORIZATION, hubAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reviewStatus\":\"IN_PROGRESS\",\"actionType\":\"REDISINFECT\",\"note\":\"현장 확인중\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.reviewStatus").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.data.actorName").value("홍성거점장"));

        mockMvc.perform(post("/api/biosecurity-violations/" + violationEntryAId + "/actions")
                .header(HttpHeaders.AUTHORIZATION, hubAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "reviewStatus": "DONE",
                          "reviewResult": "VIOLATION",
                          "actionType": "RESTRICT_ENTRY",
                          "note": "재소독 후 진입 제한 완료"
                        }
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.reviewStatus").value("DONE"))
                .andExpect(jsonPath("$.data.reviewResult").value("VIOLATION"));

        // Verify append-only 2 action rows in COM-02
        mockMvc.perform(get("/api/biosecurity-violations/" + violationEntryAId)
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.actions.length()").value(2));

        // Invalid transition DONE -> IN_PROGRESS returns 409 STATE_CONFLICT
        mockMvc.perform(post("/api/biosecurity-violations/" + violationEntryAId + "/actions")
                .header(HttpHeaders.AUTHORIZATION, hubAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reviewStatus\":\"IN_PROGRESS\",\"actionType\":\"OTHER\",\"note\":\"재오픈\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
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
        mockMvc.perform(get("/api/admin/disinfection-certificates").header(HttpHeaders.AUTHORIZATION, hubAToken))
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
                .andExpect(jsonPath("$.data.statisticsTrend.length()").value(7));

        // ADM-06: vehicleA(recent MOCK) and vehicleB(recent DEVICE) are both RECEIVING + SUSPECTED
        mockMvc.perform(get("/api/admin/gps/realtime").header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpi.receivingCount").value(2))
                .andExpect(jsonPath("$.data.kpi.suspectedCount").value(2))
                .andExpect(jsonPath("$.data.kpi.noSignalCount").value(0))
                .andExpect(jsonPath("$.data.kpi.diffs.receivingCount").value(2))
                .andExpect(jsonPath("$.data.items.length()").value(2));

        // ADM-07: MOCK + DEVICE 모두 최신 기록과 속도 추이에 포함
        mockMvc.perform(get("/api/admin/gps/realtime/" + vehicleA.getVehicleId())
                .param("hours", "3")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.drivingStatus").value("SUSPECTED"))
                .andExpect(jsonPath("$.data.gpsStatus").value("RECEIVING"))
                .andExpect(jsonPath("$.data.latitude").value(36.62))
                .andExpect(jsonPath("$.data.longitude").value(126.67))
                .andExpect(jsonPath("$.data.speedTrend.length()").value(2));

        mockMvc.perform(get("/api/admin/gps/realtime/" + vehicleB.getVehicleId())
                .param("hours", "3")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.drivingStatus").value("SUSPECTED"))
                .andExpect(jsonPath("$.data.gpsStatus").value("RECEIVING"))
                .andExpect(jsonPath("$.data.latitude").value(36.82))
                .andExpect(jsonPath("$.data.longitude").value(127.12))
                .andExpect(jsonPath("$.data.currentSpeedKmh").value(70.0))
                .andExpect(jsonPath("$.data.speedTrend.length()").value(2));

        // ADM-08
        mockMvc.perform(get("/api/admin/vehicles/" + vehicleA.getVehicleId() + "/gps-tracks")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.coordinates.length()").value(2))
                .andExpect(jsonPath("$.data.events.length()").value(2))
                .andExpect(jsonPath("$.data.summary.biosecurityStatus").value("SUSPECTED"));

        mockMvc.perform(get("/api/admin/vehicles/" + vehicleB.getVehicleId() + "/gps-tracks")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.coordinates.length()").value(2));

        // ADM-09 & ADM-10
        mockMvc.perform(get("/api/admin/facilities")
                .param("facilityType", "DISINFECTION_HUB")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.totalCount").value(3))
                .andExpect(jsonPath("$.data.summary.normalCount").value(2))
                .andExpect(jsonPath("$.data.summary.stoppedCount").value(1));

        mockMvc.perform(get("/api/admin/facilities/" + hubA.getFacilityId())
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.operationalStatus").value("NORMAL"))
                .andExpect(jsonPath("$.data.todayCount").value(1));

        // ADM-11 & ADM-12: excludes unissuedDisinfectionId!
        mockMvc.perform(get("/api/admin/disinfection-certificates")
                .header(HttpHeaders.AUTHORIZATION, controlToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.validCount").value(1))
                .andExpect(jsonPath("$.data.summary.expiredCount").value(1))
                .andExpect(jsonPath("$.data.items.length()").value(2));

        // 같은 시·군을 정식 명칭과 약칭으로 요청해도 목록과 집계에 동일하게 적용된다.
        mockMvc.perform(get("/api/admin/disinfection-certificates")
                .header(HttpHeaders.AUTHORIZATION, controlToken)
                .param("region", "충청남도,충남").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(2));

        mockMvc.perform(get("/api/admin/disinfection-certificates")
                .header(HttpHeaders.AUTHORIZATION, controlToken).param("region", "충청남도 홍성군,충남 홍성군"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].certificateNo").value("CERT-2026-0001"));

        mockMvc.perform(get("/api/admin/disinfection-certificates")
                .header(HttpHeaders.AUTHORIZATION, controlToken).param("region", "제주특별자치도"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0))
                .andExpect(jsonPath("$.data.summary.validCount").value(0));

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
                .andExpect(jsonPath("$.data.kpi.todayDetectedCount").value(2))
                .andExpect(jsonPath("$.data.kpi.needsCheckCount").value(2))
                .andExpect(jsonPath("$.data.byType.length()").value(5));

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

    private void cleanTables() {
        jdbc.update("DELETE FROM notification_read", new MapSqlParameterSource());
        jdbc.update("DELETE FROM notification", new MapSqlParameterSource());
        jdbc.update("DELETE FROM violation_action", new MapSqlParameterSource());
        jdbc.update("DELETE FROM gps_track", new MapSqlParameterSource());
        jdbc.update("DELETE FROM certificate_reprint", new MapSqlParameterSource());
        jdbc.update("DELETE FROM visit_disinfection_draft", new MapSqlParameterSource());
        jdbc.update("DELETE FROM vehicle_entry", new MapSqlParameterSource());
        jdbc.update("DELETE FROM disinfection", new MapSqlParameterSource());
        jdbc.update("DELETE FROM plate_recognition", new MapSqlParameterSource());
        jdbc.update("DELETE FROM judgment_policy", new MapSqlParameterSource());
        vehicleRepository.deleteAll();
        jdbc.update("DELETE FROM refresh_token", new MapSqlParameterSource());
        jdbc.update("DELETE FROM password_reset_token", new MapSqlParameterSource());
        jdbc.update("DELETE FROM sms_verification", new MapSqlParameterSource());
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
                    disinfect_valid_hours, redisinfect_window_hours, min_confidence,
                    duplicate_window_sec, effective_from, created_by
                ) VALUES (24, 12, 0.8500, 60, :effectiveFrom, :createdBy)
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
                INSERT INTO plate_recognition (facility_id, recognized_at, recognized_plate, confidence, result)
                VALUES (:facilityId, :recognizedAt, :plate, 0.9800, :result)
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

    private void insertDraft(long entryId, String driverName, String driverPhone, String vehicleType,
            Long issuedDisinfectionId) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("entryId", entryId)
                .addValue("driverName", driverName)
                .addValue("driverPhone", driverPhone)
                .addValue("vehicleType", vehicleType)
                .addValue("issuedDisinfectionId", issuedDisinfectionId, Types.BIGINT);
        jdbc.update("""
                INSERT INTO visit_disinfection_draft (
                    entry_id, driver_name, driver_phone, vehicle_type, issued_disinfection_id
                ) VALUES (:entryId, :driverName, :driverPhone, :vehicleType, :issuedDisinfectionId)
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
