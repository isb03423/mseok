
package com.mobility.mseok.domain.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.TestcontainersConfiguration;
import com.mobility.mseok.global.security.JwtTokenProvider;
import com.mobility.mseok.global.security.UserRole;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {"app.field.service-key=synthetic-field-test-key",
        "app.gps.api-key=synthetic-gps-test-key"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class VisitCertificateIntegrationTest {

    private static final String KEY = "synthetic-field-test-key";
    private static final String GPS_KEY = "synthetic-gps-test-key";
    private static final String PLATE = "99하0000";
    private static final HttpServer PROVIDER = startProvider();

    @DynamicPropertySource
    static void providerAddress(DynamicPropertyRegistry registry) {
        registry.add("app.field.base-url", () -> "http://127.0.0.1:" + PROVIDER.getAddress().getPort());
    }

    @AfterAll
    static void stopProvider() {
        PROVIDER.stop(0);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private JwtTokenProvider tokens;

    @Autowired
    private ObjectMapper mapper;

    private long hub;
    private long otherHub;
    private long vehicle;
    private String controlAdmin;
    private String admin;
    private String otherAdmin;
    private String driver;
    private String otherDriver;

    @BeforeEach
    void setUp() {
        hub = facility("시험 거점");
        otherHub = facility("별도 시험 거점");
        long controller = user(UserRole.CONTROL_ADMIN, null, "controller-test");
        controlAdmin = bearer(controller, UserRole.CONTROL_ADMIN);
        admin = bearer(user(UserRole.HUB_ADMIN, hub, "hub-test"), UserRole.HUB_ADMIN);
        otherAdmin = bearer(user(UserRole.HUB_ADMIN, otherHub, "second-hub-test"), UserRole.HUB_ADMIN);
        long owner = user(UserRole.DRIVER, null, "owner-test");
        driver = bearer(owner, UserRole.DRIVER);
        otherDriver = bearer(user(UserRole.DRIVER, null, "other-driver-test"), UserRole.DRIVER);
        vehicle = jdbc.sql("""
                INSERT INTO vehicle (owner_user_id, plate_no, vehicle_type, registered_at)
                VALUES (:owner, :plate, 'VT01', now() - interval '1 day') RETURNING vehicle_id
                """).param("owner", owner).param("plate", PLATE).query(Long.class).single();
        jdbc.sql("""
                INSERT INTO judgment_policy
                    (disinfect_valid_hours, redisinfect_window_hours, min_confidence, duplicate_window_sec,
                     effective_from, created_by)
                VALUES (24, 72, 0.8, 10, now() - interval '1 year', :actor)
                """).param("actor", controller).update();
    }

    @Test
    void issuesOnceAndExposesCertificateOnlyToAssignedHubAndDriver() throws Exception {
        long visit = data(mvc.perform(post("/api/hub/visits").header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"facilityId":%d,"plateNumber":"%s","vehicleType":"VT01",
                        "driverName":"테스트","driverPhone":"01000000000"}
                        """.formatted(hub, PLATE))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.registered").value(true)).andReturn()).get("visitId").asLong();

        mvc.perform(post("/api/hub/visits/{id}/entry-decisions", visit).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.judgmentReason").value("NO_RECORD"));
        mvc.perform(patch("/api/hub/visits/{id}", visit).header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"routeFrom\":\"테스트 출발지\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.draftCertificate.routeFrom").value("테스트 출발지"));
        String payload = """
                {"completedAt":"%s","idempotencyKey":"synthetic-key","disinfectionNote":"local-test"}
                """.formatted(OffsetDateTime.now());
        long certificate = data(complete(visit, admin, payload)).get("certificateId").asLong();
        assertThat(data(complete(visit, admin, payload)).get("certificateId").asLong()).isEqualTo(certificate);

        mvc.perform(get("/api/hub/disinfection-certificates/{id}", certificate)
                .header(HttpHeaders.AUTHORIZATION, admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("VALID"));
        mvc.perform(get("/api/hub/disinfection-certificates/{id}", certificate)
                .header(HttpHeaders.AUTHORIZATION, otherAdmin)).andExpect(status().isNotFound());
        mvc.perform(get("/api/hub/disinfection-certificates").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].certificateId").value(certificate));
        mvc.perform(get("/api/hub/disinfection-certificates").header(HttpHeaders.AUTHORIZATION, admin)
                .param("facilityId", String.valueOf(otherHub))).andExpect(status().isForbidden());
        mvc.perform(get("/api/me/disinfection-certificates/{id}", certificate)
                .header(HttpHeaders.AUTHORIZATION, otherDriver)).andExpect(status().isNotFound());
        mvc.perform(get("/api/me/disinfection-certificates/latest").header(HttpHeaders.AUTHORIZATION, driver)
                .param("vehicleId", String.valueOf(vehicle))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.maskedDriverPhone").value("010-****-0000"));
        mvc.perform(get("/api/me/disinfection-certificates").header(HttpHeaders.AUTHORIZATION, otherDriver))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty());
        mvc.perform(post("/api/hub/disinfection-certificates/{id}/reprint", certificate)
                .header(HttpHeaders.AUTHORIZATION, admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reprintCount").value(1));

        // 타 거점에 유효 필증으로 출입한 경우, 해당 거점도 출입 미리보기 조회는 가능하지만 재출력은 불가하다.
        String otherEvent = """
                {"facilityId":%d,"cameraCode":"mock-camera","detectedAt":"%s","recognitionResult":"SUCCESS",
                 "plateNumber":"%s","confidence":0.98,"eventKey":"cross-hub-visit"}
                """.formatted(otherHub, OffsetDateTime.now(), PLATE);
        ingest(otherEvent);
        mvc.perform(get("/api/hub/visits").header(HttpHeaders.AUTHORIZATION, otherAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].certificateId").value(certificate));
        mvc.perform(get("/api/hub/disinfection-certificates/{id}", certificate)
                .header(HttpHeaders.AUTHORIZATION, otherAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("VALID"));
        mvc.perform(post("/api/hub/disinfection-certificates/{id}/reprint", certificate)
                .header(HttpHeaders.AUTHORIZATION, otherAdmin))
                .andExpect(status().isNotFound());

        byte[] file = mvc.perform(get("/api/hub/disinfection-certificates/export")
                .header(HttpHeaders.AUTHORIZATION, admin)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsByteArray();
        try (ZipInputStream stream = new ZipInputStream(new ByteArrayInputStream(file))) {
            java.util.zip.ZipEntry entry;
            while ((entry = stream.getNextEntry()) != null && !entry.getName().equals("xl/worksheets/sheet1.xml")) {
                stream.closeEntry();
            }
            assertThat(entry).isNotNull();
            assertThat(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).contains(PLATE);
        }
    }

    @Test
    void retriesDeduplicateAndGateResultPreservesJudgment() throws Exception {
        OffsetDateTime time = OffsetDateTime.now().minusMinutes(1).withNano(0);
        String event = """
                {"facilityId":%d,"cameraCode":"mock-camera","detectedAt":"%s","recognitionResult":"SUCCESS",
                 "plateNumber":"%s","confidence":0.98,"eventKey":"unit-event"}
                """.formatted(hub, time, PLATE);
        mvc.perform(post("/internal/plate-events").contentType(MediaType.APPLICATION_JSON).content(event))
                .andExpect(status().isUnauthorized());
        JsonNode first = data(ingest(event));
        assertThat(first.get("judgmentReason").asString()).isEqualTo("NO_RECORD");
        long eventId = first.get("eventId").asLong();
        assertThat(data(ingest(event)).get("eventId").asLong()).isEqualTo(eventId);
        assertThat(data(ingest(event.replace("unit-event", "duplicate-event"))).get("entryId").asLong())
                .isEqualTo(first.get("entryId").asLong());

        String outcome = """
                {"gateCommand":"HOLD","entryResult":"ENTERED","occurredAt":"%s"}
                """.formatted(time.plusSeconds(1));
        mvc.perform(post("/internal/plate-events/{event}/gate-results", eventId).header("X-Service-Key", KEY)
                .contentType(MediaType.APPLICATION_JSON).content(outcome)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mismatchDetected").value(true));
        mvc.perform(post("/internal/plate-events/{event}/gate-results", eventId).header("X-Service-Key", KEY)
                .contentType(MediaType.APPLICATION_JSON).content(outcome.replace("ENTERED", "NOT_ENTERED")))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/hub/plate-recognitions/{id}", eventId).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recognizedPlate").value(PLATE))
                .andExpect(jsonPath("$.data.vehicleCategory").value("VT01"))
                .andExpect(jsonPath("$.data.maskedDriverName").value("o**"))
                .andExpect(jsonPath("$.data.maskedDriverPhone").value("010-****-0000"));
        mvc.perform(get("/api/hub/plate-recognitions/{id}", eventId).header(HttpHeaders.AUTHORIZATION, otherAdmin))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/hub/plate-events").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.events.length()").value(2))
                .andExpect(jsonPath("$.data.events[0].maskedDriverName").value("o**"))
                .andExpect(jsonPath("$.data.events[0].maskedDriverPhone").value("010-****-0000"));
        mvc.perform(get("/api/hub/plate-recognitions").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.pageInfo.totalElements").value(2));
        mvc.perform(get("/api/hub/plate-events").header(HttpHeaders.AUTHORIZATION, admin)
                .param("since", time.toString()).param("afterEventId", String.valueOf(eventId)).param("cameraId", "61"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.events.length()").value(1));

        long entryId = first.get("entryId").asLong();
        JsonNode notices = data(mvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.unreadCount").value(1)).andReturn());
        long noticeId = notices.get("items").get(0).get("notificationId").asLong();
        mvc.perform(patch("/api/notifications/{id}/read", noticeId).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.unreadCount").value(0));
        mvc.perform(post("/api/biosecurity-violations/{id}/actions", entryId).header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"reviewStatus":"DONE","reviewResult":"VIOLATION","actionType":"RESTRICT_ENTRY"}
                        """)).andExpect(status().isCreated());
        mvc.perform(get("/api/biosecurity-violations/{id}", entryId).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.entryRecord.reviewStatus").value("DONE"));
        mvc.perform(get("/api/biosecurity-violations/{id}", entryId).header(HttpHeaders.AUTHORIZATION, otherAdmin))
                .andExpect(status().isForbidden());
    }

    @Test
    void recordsGpsCoordinatesAndReturnsOriginalReceiptForRetry() throws Exception {
        String endpoint = "/internal/gps-tracks";
        OffsetDateTime recorded = OffsetDateTime.now().minusMinutes(3).withNano(0);
        String sample = """
                {"vehicleId":%d,"latitude":35.1234567,"longitude":128.1234567,"recordedAt":"%s","speedKmh":54.567}
                """.formatted(vehicle, recorded);

        mvc.perform(post(endpoint).contentType(MediaType.APPLICATION_JSON).content(sample))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(endpoint).header("X-Service-Key", KEY).contentType(MediaType.APPLICATION_JSON).content(sample))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(endpoint).header("X-GPS-API-Key", KEY).contentType(MediaType.APPLICATION_JSON).content(sample))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/internal/plate-events").header("X-Service-Key", GPS_KEY)
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        JsonNode receipt = data(mvc.perform(post(endpoint).header("X-GPS-API-Key", GPS_KEY)
                .contentType(MediaType.APPLICATION_JSON).content(sample))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.vehicleId").value(vehicle))
                .andExpect(jsonPath("$.data.latitude").value(35.123457))
                .andExpect(jsonPath("$.data.longitude").value(128.123457))
                .andExpect(jsonPath("$.data.speedKmh").value(54.57))
                .andExpect(jsonPath("$.data.source").value("DEVICE")).andReturn());
        assertThat(OffsetDateTime.parse(receipt.get("recordedAt").asString()).toInstant())
                .isEqualTo(recorded.toInstant());
        assertThat(OffsetDateTime.parse(receipt.get("receivedAt").asString()).toInstant())
                .isAfter(recorded.toInstant());

        mvc.perform(post(endpoint).header("X-GPS-API-Key", GPS_KEY)
                .contentType(MediaType.APPLICATION_JSON).content(sample))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.trackId").value(receipt.get("trackId").asLong()))
                .andExpect(jsonPath("$.data.speedKmh").value(54.57))
                .andExpect(jsonPath("$.data.receivedAt").value(receipt.get("receivedAt").asString()));
        assertThat(jdbc.sql("SELECT count(*) FROM gps_track WHERE vehicle_id = :vehicleId AND source = 'DEVICE'")
                .param("vehicleId", vehicle).query(Long.class).single()).isEqualTo(1L);
        assertThat(jdbc.sql("SELECT speed_kmh FROM gps_track WHERE track_id = :trackId")
                .param("trackId", receipt.get("trackId").asLong()).query(Double.class).single()).isEqualTo(54.57);

        mvc.perform(get("/api/admin/vehicles").param("gpsEquipped", "true")
                .header(HttpHeaders.AUTHORIZATION, controlAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.gpsEquippedCount").value(1))
                .andExpect(jsonPath("$.data.items[0].vehicleId").value(vehicle))
                .andExpect(jsonPath("$.data.items[0].gpsEquipped").value(true));
        mvc.perform(get("/api/admin/vehicles/{vehicleId}", vehicle).header(HttpHeaders.AUTHORIZATION, controlAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.gpsEquipped").value(true));
        mvc.perform(get("/api/admin/gps/realtime/{vehicleId}", vehicle).header(HttpHeaders.AUTHORIZATION, controlAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.gpsStatus").value("RECEIVING"))
                .andExpect(jsonPath("$.data.drivingStatus").value("DRIVING"))
                .andExpect(jsonPath("$.data.latitude").value(35.123457))
                .andExpect(jsonPath("$.data.longitude").value(128.123457))
                .andExpect(jsonPath("$.data.currentSpeedKmh").value(54.57));
    }

    @Test
    void fillsMissingGpsSpeedWithoutDuplicatingTheMeasurement() throws Exception {
        String endpoint = "/internal/gps-tracks";
        OffsetDateTime recorded = OffsetDateTime.now().minusMinutes(3).withNano(0);
        String sample = """
                {"vehicleId":%d,"latitude":35,"longitude":128,"recordedAt":"%s"}
                """.formatted(vehicle, recorded);
        JsonNode receipt = data(mvc.perform(post(endpoint).header("X-GPS-API-Key", GPS_KEY)
                .contentType(MediaType.APPLICATION_JSON).content(sample))
                .andExpect(status().isCreated()).andReturn());
        long trackId = receipt.get("trackId").asLong();
        assertThat(jdbc.sql("SELECT count(*) FROM gps_track WHERE track_id = :trackId AND speed_kmh IS NULL")
                .param("trackId", trackId).query(Long.class).single()).isEqualTo(1L);

        String speedSample = sample.replace("}", ",\"speedKmh\":0}");
        mvc.perform(post(endpoint).header("X-GPS-API-Key", GPS_KEY)
                .contentType(MediaType.APPLICATION_JSON).content(speedSample))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.trackId").value(trackId))
                .andExpect(jsonPath("$.data.speedKmh").value(0.0));
        mvc.perform(post(endpoint).header("X-GPS-API-Key", GPS_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(speedSample.replace("\"speedKmh\":0", "\"speedKmh\":10")))
                .andExpect(status().isConflict());
        assertThat(jdbc.sql("SELECT count(*) FROM gps_track WHERE vehicle_id = :vehicleId AND source = 'DEVICE'")
                .param("vehicleId", vehicle).query(Long.class).single()).isEqualTo(1L);
        assertThat(jdbc.sql("SELECT speed_kmh FROM gps_track WHERE track_id = :trackId")
                .param("trackId", trackId).query(Double.class).single()).isZero();
    }

    @Test
    void rejectsInvalidGpsRecordsAndUnknownVehicles() throws Exception {
        String endpoint = "/internal/gps-tracks";
        OffsetDateTime recorded = OffsetDateTime.now().minusMinutes(3);
        mvc.perform(post(endpoint).header("X-GPS-API-Key", GPS_KEY).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"vehicleId":%d,"latitude":91,"longitude":128,"recordedAt":"%s"}
                        """.formatted(vehicle, recorded)))
                .andExpect(status().isBadRequest());
        mvc.perform(post(endpoint).header("X-GPS-API-Key", GPS_KEY).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"vehicleId":%d,"latitude":35,"longitude":128}
                        """.formatted(vehicle)))
                .andExpect(status().isBadRequest());
        mvc.perform(post(endpoint).header("X-GPS-API-Key", GPS_KEY).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"vehicleId":%d,"latitude":35,"longitude":128,"recordedAt":"%s"}
                        """.formatted(vehicle, recorded.plusDays(1))))
                .andExpect(status().isBadRequest());
        mvc.perform(post(endpoint).header("X-GPS-API-Key", GPS_KEY).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"vehicleId":%d,"latitude":35,"longitude":128,"recordedAt":"%s"}
                        """.formatted(Long.MAX_VALUE, recorded)))
                .andExpect(status().isNotFound());
        mvc.perform(post(endpoint).header("X-GPS-API-Key", GPS_KEY).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"vehicleId":%d,"latitude":35,"longitude":128,"recordedAt":"%s","speedKmh":-1}
                        """.formatted(vehicle, recorded)))
                .andExpect(status().isBadRequest());
        mvc.perform(post(endpoint).header("X-GPS-API-Key", GPS_KEY).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"vehicleId":%d,"latitude":35,"longitude":128,"recordedAt":"%s","speedKmh":10000}
                        """.formatted(vehicle, recorded)))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.sql("SELECT count(*) FROM gps_track WHERE vehicle_id = :vehicleId")
                .param("vehicleId", vehicle).query(Long.class).single()).isZero();
    }

    @Test
    void recordsEquipmentTelemetryAndRestrictsFacility() throws Exception {
        long equipment = createEquipment();
        OffsetDateTime measured = OffsetDateTime.now().minusMinutes(3).withNano(0);
        String sample = """
                {"measuredAt":"%s","temperatureC":23.5,"pressureMpa":0.5,"chemicalRemainPct":80,
                 "flowRateLpm":3,"operatingStatus":"NORMAL"}
                """.formatted(measured);
        String telemetry = "/internal/equipments/{id}/telemetry";
        mvc.perform(post(telemetry, equipment).header("X-Service-Key", KEY).contentType(MediaType.APPLICATION_JSON)
                .content(sample)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.alertTriggered").value(true));
        mvc.perform(post(telemetry, equipment).header("X-Service-Key", KEY).contentType(MediaType.APPLICATION_JSON)
                .content(sample)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.alertTriggered").value(false));

        mvc.perform(get("/api/hub/equipments/monitoring").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.kpi.warningCount").value(1));
        mvc.perform(get("/api/hub/dashboard").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.equipmentSummary.warningCount").value(1));
        mvc.perform(get("/api/hub/biosecurity-violations/summary").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.facilityDevices[0].equipmentId").value(equipment));
        mvc.perform(get("/api/hub/equipments/{id}/telemetry", equipment).header(HttpHeaders.AUTHORIZATION, admin)
                .param("metric", "PRESSURE").param("from", measured.minusMinutes(1).toString())
                .param("to", measured.plusMinutes(1).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.series[0].value").value(0.5));
        mvc.perform(get("/api/hub/equipments/{id}/predictive-maintenance", equipment).header(HttpHeaders.AUTHORIZATION,
                admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.remainingLifeDays").value(2));
        mvc.perform(get("/api/hub/equipments/predictive-maintenance").header(HttpHeaders.AUTHORIZATION, admin)
                .param("status", "PREDICTED_FAILURE")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpi.predictedFailureCount").value(1))
                .andExpect(jsonPath("$.data.items[0].remainingDays").value(2));
        String request = """
                {"performedDate":"%s","workDescription":"압력 점검","result":"COMPLETED"}
                """.formatted(measured.toLocalDate());
        mvc.perform(
                post("/api/hub/equipments/{id}/maintenances", equipment).header(HttpHeaders.AUTHORIZATION, otherAdmin)
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/hub/equipments/{id}/maintenances", equipment).header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isCreated());
        mvc.perform(get("/api/hub/equipments/{id}/maintenances", equipment).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.pageInfo.totalElements").value(1));
        String plan = """
                {"scheduledDate":"%s","assigneeName":"테스트"}
                """.formatted(measured.toLocalDate().plusDays(1));
        mvc.perform(
                post("/api/hub/equipments/{id}/inspection-plans", equipment).header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content(plan))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.status").value("SCHEDULED"));
    }

    @ParameterizedTest(name = "EQP-02 {0} → {3}")
    @CsvSource({
            "시작과 종료가 같음, PT0S, 1d, 400",
            "종료가 시작보다 1초 앞섬, PT-1S, 1d, 400",
            "조회 기간이 31일보다 1초 짧음, PT743H59M59S, 1d, 200",
            "조회 기간이 정확히 31일, P31D, 1d, 200",
            "조회 기간이 31일보다 1초 김, P31DT1S, 1d, 400",
            "집계 구간이 정확히 1500개, PT1500M, 1m, 200",
            "집계 구간이 1500개를 1초 초과, PT1500M1S, 1m, 400",
            "지원하지 않는 집계 간격, PT1H, 2m, 400"
    })
    void telemetryChecksQueryRangeAndBucketBoundaries(String scenario, String duration, String interval,
            int expectedStatus) throws Exception {
        long equipment = createEquipment();
        OffsetDateTime from = OffsetDateTime.parse("2026-01-01T00:00:00+09:00");
        OffsetDateTime to = from.plus(Duration.parse(duration));

        var result = mvc.perform(get("/api/hub/equipments/{id}/telemetry", equipment)
                .header(HttpHeaders.AUTHORIZATION, admin).param("metric", "PRESSURE")
                .param("from", from.toString()).param("to", to.toString()).param("interval", interval))
                .andExpect(status().is(expectedStatus));
        if (expectedStatus == 200) {
            result.andExpect(jsonPath("$.data.equipmentInfo.equipmentId").value(equipment))
                    .andExpect(jsonPath("$.data.series").isArray())
                    .andExpect(jsonPath("$.data.series").isEmpty());
        } else {
            result.andExpect(jsonPath("$.code").value("INVALID_INPUT"));
        }
    }

    @ParameterizedTest(name = "HUB-10 {0} → {2}")
    @CsvSource({
            "완료 시각이 방문보다 1초 앞섬, -1, 400",
            "완료 시각이 방문과 같음, 0, 201",
            "완료 시각이 방문 하루 뒤로 아직 미래임, 86400, 400"
    })
    void completionChecksTimestampBoundaryAndDoesNotSaveInvalidRequest(String scenario, long offsetSeconds,
            int expectedStatus) throws Exception {
        long visit = data(mvc.perform(post("/api/hub/visits").header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"facilityId":%d,"plateNumber":"%s","vehicleType":"VT01"}
                        """.formatted(hub, PLATE)))
                .andExpect(status().isCreated()).andReturn()).get("visitId").asLong();
        OffsetDateTime attemptedAt = jdbc.sql("SELECT attempted_at FROM vehicle_entry WHERE entry_id = :id")
                .param("id", visit).query(OffsetDateTime.class).single();
        String payload = """
                {"completedAt":"%s","idempotencyKey":"boundary-test"}
                """.formatted(attemptedAt.plusSeconds(offsetSeconds));

        var result = mvc.perform(completionRequest(visit, admin, payload)).andExpect(status().is(expectedStatus));
        if (expectedStatus == 201) {
            result.andExpect(jsonPath("$.data.certificateId").isNumber());
            mvc.perform(completionRequest(visit, admin, payload.replace("boundary-test", "different-request")))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        } else {
            result.andExpect(jsonPath("$.code").value("INVALID_INPUT"));
        }
        assertThat(jdbc.sql("SELECT count(*) FROM disinfection WHERE facility_id = :hub")
                .param("hub", hub).query(Long.class).single()).isEqualTo(expectedStatus == 201 ? 1L : 0L);
    }

    @Test
    void capturesDriverRegistrationConsentOnlyWhenExplicitlyProvided() throws Exception {
        String request = """
                {"plateNumber":"99하0001","vehicleType":"VT01","ownershipType":"COMPANY_OR_OTHER",
                 "companyName":"테스트 업체","privacyConsent":true}
                """;
        mvc.perform(post("/api/me/vehicles").header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.APPLICATION_JSON).content(request.replace("true", "false")))
                .andExpect(status().isBadRequest());
        long id = data(mvc.perform(post("/api/me/vehicles").header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isCreated())
                .andReturn()).get("vehicleId").asLong();
        assertThat(jdbc.sql("SELECT ownership_type FROM driver_vehicle_registration WHERE vehicle_id = :id")
                .param("id", id).query(String.class).single()).isEqualTo("COMPANY_OR_OTHER");
    }

    @Test
    void recognitionAndCertificateFillOwnerContactAndClearOnPlateCorrection() throws Exception {
        OffsetDateTime time = OffsetDateTime.now().minusMinutes(1).withNano(0);
        String event = """
                {"facilityId":%d,"cameraCode":"mock-camera","detectedAt":"%s","recognitionResult":"SUCCESS",
                 "plateNumber":"%s","confidence":0.98,"eventKey":"owner-contact-event"}
                """.formatted(hub, time, PLATE);
        long recognitionId = data(ingest(event)).get("eventId").asLong();

        long visitId = data(mvc.perform(post("/api/hub/visits").header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"facilityId":%d,"recognitionId":%d,"plateNumber":"%s"}
                        """.formatted(hub, recognitionId, PLATE)))
                .andExpect(status().isCreated()).andReturn()).get("visitId").asLong();

        mvc.perform(patch("/api/hub/visits/{id}", visitId).header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"plateNumber\":\"88허9999\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.registered").value(false));
        mvc.perform(get("/api/hub/plate-recognitions/{id}", recognitionId).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.vehicleCategory").doesNotExist())
                .andExpect(jsonPath("$.data.maskedDriverName").doesNotExist())
                .andExpect(jsonPath("$.data.maskedDriverPhone").doesNotExist());

        mvc.perform(patch("/api/hub/visits/{id}", visitId).header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"plateNumber\":\"" + PLATE + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.registered").value(true));
        long certificateId = data(complete(visitId, admin, """
                {"completedAt":"%s","idempotencyKey":"owner-contact-cert"}
                """.formatted(OffsetDateTime.now()))).get("certificateId").asLong();

        mvc.perform(get("/api/hub/disinfection-certificates/{id}", certificateId)
                .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.vehicleType").value("VT01"))
                .andExpect(jsonPath("$.data.maskedDriverName").value("o**"))
                .andExpect(jsonPath("$.data.maskedDriverPhone").value("010-****-0000"));
    }

    @Test
    void brokersCameraSessionOnlyForAllowedCamera() throws Exception {
        mvc.perform(get("/api/hub/camera-streams").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.cameras[0].cameraId").value(61));
        mvc.perform(post("/api/hub/cameras/61/live-sessions").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.sessionId").value("local-session"));
        mvc.perform(post("/api/hub/cameras/97/live-sessions").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNotFound());
    }

    private static HttpServer startProvider() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/internal/", exchange -> {
                try (exchange) {
                    if (!KEY.equals(exchange.getRequestHeaders().getFirst("X-Service-Key"))) {
                        exchange.sendResponseHeaders(401, -1);
                        return;
                    }
                    String path = exchange.getRequestURI().getPath();
                    String data;
                    int status = 200;
                    if (path.equals("/internal/cameras")) {
                        data = """
                                {"cameras":[{"cameraId":61,"cameraCode":"mock-camera",
                                  "name":"합성 CCTV","status":"ONLINE","streamType":"MJPEG"}]}
                                """;
                    } else if (path.endsWith("/61/live-sessions") && exchange.getRequestMethod().equals("POST")) {
                        if (!"MJPEG".equals(
                                new ObjectMapper().readTree(exchange.getRequestBody()).path("protocol").asText())) {
                            exchange.sendResponseHeaders(400, -1);
                            return;
                        }
                        status = 201;
                        data = """
                                {"sessionId":"local-session","playbackUrl":"https://example.test/live.mjpg",
                                 "expiresAt":"2026-12-12T12:00:00+09:00"}
                                """;
                    } else if (path.endsWith("/predictions") && exchange.getRequestMethod().equals("POST")) {
                        data = """
                                {"predictedStatus":"PREDICTED_FAILURE","remainingLifeDays":2,"riskLevel":"HIGH",
                                 "predictedFailureDate":"2026-12-13","predictedCause":"시험 예측","healthScoreSeries":[]}
                                """;
                    } else {
                        exchange.sendResponseHeaders(404, -1);
                        return;
                    }
                    byte[] response = ("""
                            {"code":"SUCCESS","data":%s}
                            """.formatted(data)).getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(status, response.length);
                    exchange.getResponseBody().write(response);
                }
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private MvcResult complete(long visit, String actor, String payload) throws Exception {
        return mvc.perform(completionRequest(visit, actor, payload)).andExpect(status().isCreated()).andReturn();
    }

    private MockHttpServletRequestBuilder completionRequest(long visit, String actor, String payload) {
        return post("/api/hub/visits/{id}/disinfection-completion", visit).header(HttpHeaders.AUTHORIZATION, actor)
                .contentType(MediaType.APPLICATION_JSON).content(payload);
    }

    private long createEquipment() {
        return jdbc.sql("""
                INSERT INTO equipment (facility_id, equipment_name, pressure_min_mpa, operating_hours)
                VALUES (:hub, '시험 분사기', 1.0, 24) RETURNING equipment_id
                """).param("hub", hub).query(Long.class).single();
    }

    private MvcResult ingest(String payload) throws Exception {
        return mvc.perform(post("/internal/plate-events").header("X-Service-Key", KEY)
                .contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isCreated()).andReturn();
    }

    private JsonNode data(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsByteArray()).get("data");
    }

    private long facility(String name) {
        return jdbc
                .sql("""
                        INSERT INTO facility (facility_name, facility_type) VALUES (:name,
                            'DISINFECTION_HUB') RETURNING facility_id
                        """)
                .param("name", name).query(Long.class).single();
    }

    private long user(UserRole role, Long facility, String name) {
        return jdbc.sql("""
                INSERT INTO user_account (user_name, role, facility_id, login_id, password_hash, phone)
                VALUES (:name, :role, :facility, :login, :password, :phone) RETURNING user_id
                """).param("name", name).param("role", role.name()).param("facility", facility)
                .param("login", role == UserRole.DRIVER ? null : name)
                .param("password", role == UserRole.DRIVER ? null : "unused-synthetic-hash")
                .param("phone",
                        name.equals("owner-test")
                                ? "01000000000"
                                : name.equals("other-driver-test") ? "01000000001" : null)
                .query(Long.class).single();
    }

    private String bearer(long user, UserRole role) {
        return "Bearer " + tokens.issueAccessToken(user, role);
    }
}
