
package com.mobility.mseok.domain.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.TestcontainersConfiguration;
import com.mobility.mseok.domain.control.support.ControlClock;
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

    private long defaultDestination;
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
        defaultDestination = farm("합성 농가");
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
        jdbc.sql("DELETE FROM judgment_policy").update();
        jdbc.sql("""
                INSERT INTO judgment_policy
                    (disinfect_valid_hours, redisinfect_window_hours, min_detection_confidence,
                     min_ocr_confidence, duplicate_window_sec, effective_from, created_by)
                VALUES (24, 72, 0.5, 0.8, 10, now() - interval '1 year', :actor)
                """).param("actor", controller).update();
    }

    @Test
    void issuesOnceAndExposesCertificateOnlyToAssignedHubAndDriver() throws Exception {
        JsonNode event = plateEvent(hub, OffsetDateTime.now().minusSeconds(5), "SUCCESS", PLATE, 0.98,
                "issue-once-event");
        long visit = event.get("entryId").asLong();

        assertThat(jdbc.sql("SELECT judgment_reason FROM vehicle_entry WHERE entry_id = :id")
                .param("id", visit).query(String.class).single()).isEqualTo("NO_RECORD");
        jdbc.sql("UPDATE facility SET address = '합성 주소' WHERE facility_id = :id").param("id", hub).update();
        String payload = """
                {"destinationFacilityId":%d,"completedAt":"%s","vehicleType":"VT01",
                 "driverName":"테스트","driverPhone":"01000000000",
                 "routeFrom":"테스트 출발지","idempotencyKey":"synthetic-key","disinfectionNote":"local-test",
                 "disinfectionZoneType":"발생지, 위험지역, 기타","regionName":"합성 소독지역"}
                """.formatted(defaultDestination, OffsetDateTime.now());
        JsonNode issued = data(complete(visit, admin, payload));
        String number = issued.get("certificateNo").asString();
        long certificate = issued.get("certificateId").asLong();
        assertThat(issued.get("qrPayload").asString()).isEqualTo(number);
        assertThat(issued.get("disinfectionZoneType").asString()).isEqualTo("발생지, 위험지역, 기타");
        assertThat(issued.get("regionName").asString()).isEqualTo("합성 소독지역");
        assertThat(jdbc.sql("SELECT disinfection_zone_type, region_name FROM disinfection WHERE disinfection_id = :id")
                .param("id", certificate).query().singleRow())
                .containsEntry("disinfection_zone_type", "발생지, 위험지역, 기타")
                .containsEntry("region_name", "합성 소독지역");
        JsonNode retried = data(complete(visit, admin, payload));
        assertThat(retried.get("certificateId").asLong()).isEqualTo(certificate);
        assertThat(retried.get("certificateNo").asString()).isEqualTo(number);

        mvc.perform(get("/api/hub/disinfection-certificates/{id}", certificate)
                .header(HttpHeaders.AUTHORIZATION, admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("VALID"))
                .andExpect(jsonPath("$.data.routeFrom").value("테스트 출발지"))
                .andExpect(jsonPath("$.data.disinfectionZoneType").value("발생지, 위험지역, 기타"))
                .andExpect(jsonPath("$.data.facilityAddress").value("합성 주소"))
                .andExpect(jsonPath("$.data.regionName").value("합성 소독지역"))
                .andExpect(jsonPath("$.data.maskedDriverName").value("테**"));
        mvc.perform(get("/api/admin/disinfection-certificates/{id}", certificate)
                .header(HttpHeaders.AUTHORIZATION, controlAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.disinfectionZoneType").value("발생지, 위험지역, 기타"))
                .andExpect(jsonPath("$.data.facilityAddress").value("합성 주소"))
                .andExpect(jsonPath("$.data.regionName").value("합성 소독지역"));
        mvc.perform(get("/api/hub/disinfection-certificates/{id}", certificate)
                .header(HttpHeaders.AUTHORIZATION, otherAdmin)).andExpect(status().isNotFound());
        mvc.perform(get("/api/me/disinfection-certificates/{id}", certificate)
                .header(HttpHeaders.AUTHORIZATION, otherDriver)).andExpect(status().isNotFound());
        mvc.perform(
                get("/api/me/disinfection-certificates/{id}", certificate).header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.disinfectionZoneType").value("발생지, 위험지역, 기타"))
                .andExpect(jsonPath("$.data.facilityAddress").value("합성 주소"))
                .andExpect(jsonPath("$.data.regionName").value("합성 소독지역"))
                .andExpect(jsonPath("$.data.maskedDriverPhone").value("010-****-0000"));
        mvc.perform(get("/api/me/disinfection-certificates").header(HttpHeaders.AUTHORIZATION, otherDriver))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty());
        mvc.perform(post("/api/hub/disinfection-certificates/{id}/reprint", certificate)
                .header(HttpHeaders.AUTHORIZATION, admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reprintCount").value(1))
                .andExpect(jsonPath("$.data.printPayload.disinfectionZoneType").value("발생지, 위험지역, 기타"))
                .andExpect(jsonPath("$.data.printPayload.regionName").value("합성 소독지역"))
                .andExpect(jsonPath("$.data.certificateNo").value(number));

        // 이전 유효 필증은 미리보기만 가능하고 새 거점의 방문은 완료 전까지 미이행이다.
        String otherEvent = """
                {"facilityId":%d,"cameraCode":"mock-camera","detectedAt":"%s","recognitionResult":"SUCCESS",
                 "plateNumber":"%s","detectionConfidence":0.98,"ocrConfidence":0.98,"eventKey":"cross-hub-visit"}
                """.formatted(otherHub, OffsetDateTime.now(), PLATE);
        ingest(otherEvent);
        mvc.perform(get("/api/hub/visits").header(HttpHeaders.AUTHORIZATION, otherAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].disinfectionStatus").value("UNCONFIRMED"))
                .andExpect(jsonPath("$.data.items[0].certificateId").value(certificate));
        mvc.perform(get("/api/hub/disinfection-certificates/{id}", certificate)
                .header(HttpHeaders.AUTHORIZATION, otherAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("VALID"));
        mvc.perform(post("/api/hub/disinfection-certificates/{id}/reprint", certificate)
                .header(HttpHeaders.AUTHORIZATION, otherAdmin))
                .andExpect(status().isNotFound());
        mvc.perform(completionRequest(visit, admin, payload.replace("합성 소독지역", "변경 지역")))
                .andExpect(status().isConflict());
    }

    @Test
    void savesHubAddressWithoutZoneSelection() throws Exception {
        // 발급 후 시설 정보가 바뀌어도 필증에는 발급 시점의 주소가 남는다.
        String address = "경기도 고양시 덕양구 합성로 1";
        jdbc.sql("UPDATE facility SET address = :address WHERE facility_id = :id")
                .param("address", address).param("id", hub).update();
        long visit = plateEvent(hub, OffsetDateTime.now().minusSeconds(5), "SUCCESS", PLATE, 0.98,
                "address-only-event").get("entryId").asLong();
        String payload = """
                {"destinationFacilityId":%d,"completedAt":"%s","idempotencyKey":"address-only"}
                """.formatted(defaultDestination, OffsetDateTime.now());
        JsonNode issued = data(complete(visit, admin, payload));
        assertThat(issued.get("facilityAddress").asString()).isEqualTo(address);
        jdbc.sql("UPDATE facility SET address = NULL WHERE facility_id = :id").param("id", hub).update();
        assertThat(jdbc.sql("SELECT facility_address FROM disinfection WHERE entry_id = :id")
                .param("id", visit).query(String.class).single()).isEqualTo(address);
    }

    @ParameterizedTest
    @CsvSource({"잘못된 분류, 합성 소독지역", "발생지, 합성 소독지역", "기타, ''", "'발생지, 기타', '   '"})
    void rejectsInvalidDisinfectionRegion(String zoneType, String regionName) throws Exception {
        long visit = plateEvent(hub, OffsetDateTime.now().minusSeconds(5), "SUCCESS", PLATE, 0.98,
                "invalid-region-event").get("entryId").asLong();
        String payload = """
                {"destinationFacilityId":%d,"completedAt":"%s","idempotencyKey":"invalid-region",
                 "disinfectionZoneType":"%s","regionName":"%s"}
                """.formatted(defaultDestination, OffsetDateTime.now(), zoneType, regionName);
        mvc.perform(completionRequest(visit, admin, payload)).andExpect(status().isBadRequest());
        assertThat(jdbc.sql("SELECT count(*) FROM disinfection WHERE entry_id = :id")
                .param("id", visit).query(Long.class).single()).isZero();
    }

    @Test
    void certificateNumbersUseFacilityAndKoreanIssueDateWithAnIndependentDailySequence() throws Exception {
        LocalDate today = LocalDate.now(ControlClock.KST_ZONE);
        String date = today.format(DateTimeFormatter.BASIC_ISO_DATE);
        jdbc.sql("""
                INSERT INTO certificate_issue_counter (facility_id, issue_date, last_number)
                VALUES (:facility, :yesterday, 99)
                """).param("facility", hub).param("yesterday", today.minusDays(1)).update();
        OffsetDateTime time = OffsetDateTime.now().minusMinutes(2).withNano(0);
        long firstVisit = plateEvent(hub, time, "SUCCESS", PLATE, 0.98, "daily-first").get("entryId").asLong();
        long secondVisit = plateEvent(hub, time.plusSeconds(30), "SUCCESS", PLATE, 0.98, "daily-second")
                .get("entryId").asLong();
        long otherVisit = plateEvent(otherHub, time.plusSeconds(60), "SUCCESS", PLATE, 0.98, "daily-other")
                .get("entryId").asLong();
        String firstPayload = """
                {"destinationFacilityId":%d,"completedAt":"%s","idempotencyKey":"daily-first"}
                """.formatted(defaultDestination, time.plusSeconds(5));
        assertThat(data(complete(firstVisit, admin, firstPayload)).get("certificateNo").asString())
                .isEqualTo(hub + date + "000001");
        assertThat(data(complete(firstVisit, admin, firstPayload)).get("certificateNo").asString())
                .isEqualTo(hub + date + "000001");
        assertThat(data(complete(secondVisit, admin, """
                {"destinationFacilityId":%d,"completedAt":"%s","idempotencyKey":"daily-second"}
                """.formatted(defaultDestination, time.plusSeconds(35)))).get("certificateNo").asString())
                .isEqualTo(hub + date + "000002");
        assertThat(data(complete(otherVisit, otherAdmin, """
                {"destinationFacilityId":%d,"completedAt":"%s","idempotencyKey":"daily-other"}
                """.formatted(defaultDestination, time.plusSeconds(65)))).get("certificateNo").asString())
                .isEqualTo(otherHub + date + "000001");
    }

    @Test
    void retriesDeduplicateAndGateResultPreservesJudgment() throws Exception {
        OffsetDateTime time = OffsetDateTime.now().minusMinutes(1).withNano(0);
        String event = """
                {"facilityId":%d,"cameraCode":"mock-camera","detectedAt":"%s","recognitionResult":"SUCCESS",
                 "plateNumber":"%s","detectionConfidence":0.99,"ocrConfidence":0.98,
                 "eventKey":"unit-event"}
                """.formatted(hub, time, PLATE);
        mvc.perform(post("/internal/plate-events").contentType(MediaType.APPLICATION_JSON).content(event))
                .andExpect(status().isUnauthorized());
        JsonNode first = data(ingest(event));
        assertThat(first.get("judgmentReason").asString()).isEqualTo("NO_RECORD");
        long eventId = first.get("eventId").asLong();
        assertThat(data(ingest(event)).get("eventId").asLong()).isEqualTo(eventId);
        assertThat(jdbc.sql("SELECT detection_confidence FROM plate_recognition WHERE recognition_id = :id")
                .param("id", eventId).query(BigDecimal.class).single()).isEqualByComparingTo("0.99");
        assertThat(jdbc.sql("SELECT ocr_confidence FROM plate_recognition WHERE recognition_id = :id")
                .param("id", eventId).query(BigDecimal.class).single()).isEqualByComparingTo("0.98");
        assertThat(data(ingest(event.replace("unit-event", "duplicate-event"))).get("entryId").asLong())
                .isEqualTo(first.get("entryId").asLong());
        assertThat(data(ingest(event.replace("unit-event", "late-delivery").replace(time.toString(),
                time.minusSeconds(1).toString()))).get("entryId").asLong()).isEqualTo(first.get("entryId").asLong());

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
                .andExpect(jsonPath("$.data.detectionConfidence").value(0.99))
                .andExpect(jsonPath("$.data.ocrConfidence").value(0.98))
                .andExpect(jsonPath("$.data.recognizedPlate").value(PLATE))
                .andExpect(jsonPath("$.data.vehicleCategory").value("VT01"))
                .andExpect(jsonPath("$.data.maskedDriverName").value("o**"))
                .andExpect(jsonPath("$.data.maskedDriverPhone").value("010-****-0000"));
        mvc.perform(get("/api/hub/plate-recognitions/{id}", eventId).header(HttpHeaders.AUTHORIZATION, otherAdmin))
                .andExpect(status().isNotFound());
        jdbc.sql("""
                INSERT INTO plate_recognition (facility_id, camera_code, recognized_at, result, event_key)
                VALUES (:hub, 'DEMO-CAM-1', :future, 'FAIL', 'demo-trip-future')
                """).param("hub", hub).param("future", time.plusHours(8)).update();
        mvc.perform(get("/api/hub/plate-events").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.events.length()").value(3))
                .andExpect(jsonPath("$.data.events[0].detectionConfidence").value(0.99))
                .andExpect(jsonPath("$.data.events[0].ocrConfidence").value(0.98))
                .andExpect(jsonPath("$.data.events[0].maskedDriverName").value("o**"))
                .andExpect(jsonPath("$.data.events[0].maskedDriverPhone").value("010-****-0000"));
        mvc.perform(get("/api/hub/plate-events").header(HttpHeaders.AUTHORIZATION, admin)
                .param("since", time.toString()).param("afterEventId", String.valueOf(eventId)).param("cameraId", "61"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.events.length()").value(1));

        long entryId = first.get("entryId").asLong();
        mvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.unreadCount").value(0));
        mvc.perform(post("/api/biosecurity-violations/{id}/actions", entryId).header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"reviewStatus":"DONE","reviewResult":"VIOLATION","actionType":"RESTRICT_ENTRY"}
                        """)).andExpect(status().isNotFound());
        mvc.perform(get("/api/biosecurity-violations/{id}", entryId).header(HttpHeaders.AUTHORIZATION, controlAdmin))
                .andExpect(status().isNotFound());
    }

    @Test
    void manualRecognitionStoresBothModelConfidences() throws Exception {
        long id = data(mvc.perform(post("/api/hub/cameras/61/plate-recognitions")
                .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.confidence").doesNotExist())
                .andExpect(jsonPath("$.data.detectionConfidence").value(0.91))
                .andExpect(jsonPath("$.data.ocrConfidence").value(0.96))
                .andReturn()).get("eventId").asLong();
        assertThat(jdbc.sql("SELECT detection_confidence FROM plate_recognition WHERE recognition_id = :id")
                .param("id", id).query(BigDecimal.class).single()).isEqualByComparingTo("0.91");
        assertThat(jdbc.sql("SELECT ocr_confidence FROM plate_recognition WHERE recognition_id = :id")
                .param("id", id).query(BigDecimal.class).single()).isEqualByComparingTo("0.96");
    }

    @Test
    void appliesDetectionAndOcrThresholdsIndependently() throws Exception {
        OffsetDateTime time = OffsetDateTime.now().minusMinutes(1).withNano(0);
        JsonNode accepted = plateEvent(hub, time, "SUCCESS", PLATE, 0.5, 0.8, "split-accepted");
        JsonNode weakDetection = plateEvent(hub, time.plusSeconds(15), "SUCCESS", PLATE, 0.49, 0.98,
                "split-low-detection");
        JsonNode weakOcr = plateEvent(hub, time.plusSeconds(30), "SUCCESS", PLATE, 0.95, 0.79,
                "split-low-ocr");

        assertThat(accepted.get("registered").asBoolean()).isTrue();
        assertThat(accepted.get("gateCommand").asString()).isEqualTo("OPEN");
        for (JsonNode event : List.of(weakDetection, weakOcr)) {
            assertThat(event.get("registered").asBoolean()).isTrue();
            assertThat(event.get("gateCommand").asString()).isEqualTo("OPEN");
            mvc.perform(get("/api/hub/plate-recognitions/{id}", event.get("eventId").asLong())
                    .header(HttpHeaders.AUTHORIZATION, admin))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.result").value("LOW_CONFIDENCE"));
        }
        mvc.perform(get("/api/hub/plate-recognitions/{id}", accepted.get("eventId").asLong())
                .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.result").value("SUCCESS"))
                .andExpect(jsonPath("$.data.detectionConfidence").value(0.5))
                .andExpect(jsonPath("$.data.ocrConfidence").value(0.8))
                .andExpect(jsonPath("$.data.confidence").doesNotExist());
    }

    @Test
    void plateEventsIncludeUnreadableAutomaticRecognition() throws Exception {
        OffsetDateTime time = OffsetDateTime.now().minusMinutes(1).withNano(0);
        JsonNode success = plateEvent(hub, time, "SUCCESS", PLATE, 0.98, "ultrasonic-success");
        JsonNode failed = plateEvent(hub, time.plusSeconds(1), "FAIL", null, 0, "ultrasonic-failed");
        JsonNode uncertain = plateEvent(hub, time.plusSeconds(2), "LOW_CONFIDENCE", null, 0, "ultrasonic-uncertain");
        plateEvent(otherHub, time.plusSeconds(3), "FAIL", null, 0, "ultrasonic-other");
        assertThat(failed.path("entryId").isNull()).isTrue();
        assertThat(failed.path("gateCommand").asString()).isEqualTo("HOLD");
        assertThat(uncertain.path("entryId").isNull()).isTrue();
        JsonNode replay = plateEvent(hub, time.plusSeconds(1), "FAIL", null, 0, "ultrasonic-failed");
        assertThat(replay.path("eventId").asLong()).isEqualTo(failed.path("eventId").asLong());
        assertThat(replay.path("entryId").isNull()).isTrue();
        assertThat(jdbc.sql("SELECT count(*) FROM plate_recognition WHERE facility_id = :hub")
                .param("hub", hub).query(Long.class).single()).isEqualTo(3L);
        assertThat(jdbc.sql("SELECT count(*) FROM vehicle_entry WHERE facility_id = :hub")
                .param("hub", hub).query(Long.class).single()).isEqualTo(1L);
        mvc.perform(get("/api/hub/plate-events").header(HttpHeaders.AUTHORIZATION, admin)
                .param("since", time.toString()).param("afterEventId", success.get("eventId").asString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.events.length()").value(2))
                .andExpect(jsonPath("$.data.events[0].eventId").value(failed.get("eventId").asLong()))
                .andExpect(jsonPath("$.data.events[0].plateNumber").isEmpty())
                .andExpect(jsonPath("$.data.events[0].recognitionStatus").value("FAIL"))
                .andExpect(jsonPath("$.data.events[0].visitId").isEmpty())
                .andExpect(jsonPath("$.data.events[1].eventId").value(uncertain.get("eventId").asLong()))
                .andExpect(jsonPath("$.data.events[1].plateNumber").isEmpty())
                .andExpect(jsonPath("$.data.events[1].recognitionStatus").value("LOW_CONFIDENCE"))
                .andExpect(jsonPath("$.data.events[1].visitId").isEmpty())
                .andExpect(jsonPath("$.data.nextCursor.afterEventId").value(uncertain.get("eventId").asLong()));
        mvc.perform(get("/api/hub/plate-recognitions/{id}", failed.get("eventId").asLong())
                .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.result").value("FAIL"))
                .andExpect(jsonPath("$.data.visitId").isEmpty());
    }

    @Test
    void lowConfidenceHubPlateUsesRegisteredVehicleFlow() throws Exception {
        OffsetDateTime time = OffsetDateTime.now().minusMinutes(1).withNano(0);
        JsonNode matching = plateEvent(hub, time, "SUCCESS", PLATE, 0.4, "candidate-registered");
        JsonNode unknown = plateEvent(hub, time.plusSeconds(1), "LOW_CONFIDENCE", "88허9999", 0.4,
                "candidate-unregistered");
        assertThat(matching.get("registered").asBoolean()).isTrue();
        assertThat(matching.get("gateCommand").asString()).isEqualTo("OPEN");
        assertThat(unknown.get("registered").asBoolean()).isFalse();
        assertThat(unknown.get("judgmentReason").asString()).isEqualTo("UNREGISTERED");
        assertThat(unknown.get("gateCommand").asString()).isEqualTo("HOLD");
        long recognitionId = matching.get("eventId").asLong();

        mvc.perform(get("/api/hub/plate-events").header(HttpHeaders.AUTHORIZATION, admin)
                .param("since", time.minusSeconds(1).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.events[0].recognitionStatus").value("LOW_CONFIDENCE"))
                .andExpect(jsonPath("$.data.events[0].registered").value(true))
                .andExpect(jsonPath("$.data.events[1].registered").value(false));
        mvc.perform(get("/api/hub/plate-recognitions/{id}", recognitionId)
                .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.registered").value(true))
                .andExpect(jsonPath("$.data.maskedDriverName").isNotEmpty());

        long visitId = matching.get("entryId").asLong();
        long certificateId = data(complete(visitId, admin, """
                {"destinationFacilityId":%d,"completedAt":"%s","idempotencyKey":"low-confidence-certificate"}
                """.formatted(defaultDestination, OffsetDateTime.now()))).get("certificateId").asLong();
        mvc.perform(get("/api/hub/plate-recognitions/{id}", recognitionId)
                .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.candidateRegistered").isEmpty())
                .andExpect(jsonPath("$.data.registered").value(true))
                .andExpect(jsonPath("$.data.plateNumber").value(PLATE))
                .andExpect(jsonPath("$.data.certificateId").value(certificateId))
                .andExpect(jsonPath("$.data.hasVisitDraft").doesNotExist())
                .andExpect(jsonPath("$.data.correctedPlate").isEmpty());
    }

    @Test
    void detectsLivestockArrivalsImmediatelyAndScopesNotifications() throws Exception {
        long farm = farm("Farm A");
        String livestockAdmin = livestockAdmin(farm);
        long checkpoint = checkpoint("Checkpoint A");
        OffsetDateTime time = OffsetDateTime.now().minusHours(2).withNano(0);
        JsonNode hubEntry = plateEvent(hub, time, "SUCCESS", PLATE, 0.98, "hub");
        assertThat(hubEntry.get("gateCommand").asString()).isEqualTo("OPEN");
        gate(hubEntry, "OPEN", "ENTERED", time.plusSeconds(1));
        JsonNode checkpointEntry = plateEvent(checkpoint, time.plusMinutes(1), "SUCCESS", PLATE, 0.98, "checkpoint");
        gate(checkpointEntry, "HOLD", "ENTERED", time.plusMinutes(1).plusSeconds(1));
        expectNotifications(controlAdmin, 0);
        expectNotifications(livestockAdmin, 0);

        // 차단기 결과를 기다리지 않고 번호판 인식 즉시 위반으로 조회된다.
        JsonNode noRecord = plateEvent(farm, time.plusMinutes(3), "SUCCESS", PLATE, 0.98, "no-record");
        assertThat(noRecord.get("gateCommand").asString()).isEqualTo("HOLD");
        assertThat(noRecord.get("violationType").asString()).isEqualTo("NO_RECORD");
        expectNotifications(controlAdmin, 1);
        expectNotifications(livestockAdmin, 1);
        // 같은 인식 이벤트를 다시 보내거나 중복 인식돼도 알림이 늘지 않는다.
        plateEvent(farm, time.plusMinutes(3), "SUCCESS", PLATE, 0.98, "no-record");
        plateEvent(farm, time.plusMinutes(3).plusSeconds(2), "SUCCESS", PLATE, 0.98, "no-record-duplicate");
        expectNotifications(controlAdmin, 1);
        expectNotifications(livestockAdmin, 1);
        // 장비 결과가 시설 관리자의 승인·거절을 대신할 수 없다.
        mvc.perform(post("/internal/plate-events/{event}/gate-results", noRecord.get("eventId").asLong())
                .header("X-Service-Key", KEY).contentType(MediaType.APPLICATION_JSON).content("""
                        {"gateCommand":"HOLD","entryResult":"ENTERED","occurredAt":"%s"}
                        """.formatted(time.plusMinutes(3).plusSeconds(3)))).andExpect(status().isConflict());

        plateEvent(farm, time.plusMinutes(4), "SUCCESS", "88허9999", 0.98, "unregistered");
        JsonNode lowConfidence = plateEvent(farm, time.plusMinutes(5), "SUCCESS", PLATE, 0.4, "uncertain");
        // 저신뢰도 후보와 완전 미인식은 시설 관리자만 확인한다.
        assertThat(lowConfidence.get("violationType").isNull()).isTrue();
        assertThat(lowConfidence.get("judgmentReason").asString()).isEqualTo("RECOGNITION_FAIL");
        JsonNode failed = plateEvent(farm, time.plusMinutes(6), "FAIL", null, 0, "failed");
        assertThat(failed.get("gateCommand").asString()).isEqualTo("HOLD");
        assertThat(failed.get("violationType").isNull()).isTrue();
        assertThat(failed.get("judgmentReason").asString()).isEqualTo("RECOGNITION_FAIL");
        expectNotifications(controlAdmin, 2);
        expectNotifications(livestockAdmin, 4);
        mvc.perform(get("/api/biosecurity-violations").header(HttpHeaders.AUTHORIZATION, controlAdmin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.pageInfo.totalElements").value(2))
                .andExpect(jsonPath("$.data.items[0].violationType").value("UNREGISTERED"))
                .andExpect(jsonPath("$.data.items[1].violationType").value("NO_RECORD"));
        mvc.perform(get("/api/biosecurity-violations").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty());
        mvc.perform(get("/api/admin/biosecurity-violations/summary").header(HttpHeaders.AUTHORIZATION, controlAdmin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.byType.length()").value(4));

        jdbc.sql("""
                INSERT INTO disinfection (vehicle_id, plate_no, facility_id, completed_at, valid_until,
                    certificate_no, certificate_at)
                VALUES (:vehicle, :plate, :hub, :at, :validUntil, 'FARM-TEST-CERT', :at)
                """).param("vehicle", vehicle).param("plate", PLATE).param("hub", hub)
                .param("at", time.plusMinutes(7)).param("validUntil", time.plusMinutes(8)).update();
        JsonNode expired = plateEvent(farm, time.plusMinutes(9), "SUCCESS", PLATE, 0.98, "expired");
        assertThat(expired.get("judgmentReason").asString()).isEqualTo("EXPIRED");
        assertThat(expired.get("gateCommand").asString()).isEqualTo("HOLD");
        assertThat(expired.get("violationType").isNull()).isTrue();
        // 필증 만료는 축산관계시설 관리자에게만 알린다.
        expectNotifications(controlAdmin, 2);
        expectNotifications(livestockAdmin, 5);

        JsonNode riskSource = plateEvent(checkpoint, time.plusMinutes(9).plusSeconds(20), "SUCCESS", PLATE, 0.98,
                "risk-source");
        gate(riskSource, "HOLD", "ENTERED", time.plusMinutes(9).plusSeconds(21));
        long otherFacility = livestockFacility("Livestock B");
        JsonNode risk = plateEvent(otherFacility, time.plusMinutes(10), "SUCCESS", PLATE, 0.98, "risk");
        assertThat(risk.get("judgmentReason").asString()).isEqualTo("EXPIRED");
        assertThat(risk.get("violationType").isNull()).isTrue();
        expectNotifications(controlAdmin, 2);
        expectNotifications(livestockAdmin, 5);

        jdbc.sql("""
                INSERT INTO disinfection (vehicle_id, plate_no, facility_id, completed_at, valid_until,
                    certificate_no, certificate_at)
                VALUES (:vehicle, :plate, :hub, :at, :validUntil, 'FARM-VALID-CERT', :at)
                """).param("vehicle", vehicle).param("plate", PLATE).param("hub", hub)
                .param("at", time.plusMinutes(11)).param("validUntil", time.plusDays(1)).update();
        JsonNode valid = plateEvent(farm, time.plusMinutes(12), "SUCCESS", PLATE, 0.98, "valid");
        assertThat(valid.get("judgment").asString()).isEqualTo("FULFILLED");
        assertThat(valid.get("gateCommand").asString()).isEqualTo("HOLD");
        expectNotifications(livestockAdmin, 6);
        mvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, livestockAdmin))
                .andExpect(jsonPath("$.data.items[0].severity").value("INFO"))
                .andExpect(jsonPath("$.data.items[0].title").value("차량 도착 · 소독필증 유효"));

        mvc.perform(get("/api/biosecurity-violations").header(HttpHeaders.AUTHORIZATION, controlAdmin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.pageInfo.totalElements").value(2));
        JsonNode central = data(mvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, controlAdmin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.unreadCount").value(2)).andReturn());
        long notificationId = central.get("items").get(0).get("notificationId").asLong();
        for (String token : List.of(admin, livestockAdmin)) {
            mvc.perform(patch("/api/notifications/{id}/read", notificationId).header(HttpHeaders.AUTHORIZATION, token))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void correctingLivestockPlateRejudgesViolationAndNotifications() throws Exception {
        long farm = farm("Correction Farm");
        String livestockAdmin = livestockAdmin(farm);
        OffsetDateTime time = OffsetDateTime.now().minusMinutes(5).withNano(0);
        jdbc.sql("""
                INSERT INTO disinfection (vehicle_id, plate_no, facility_id, completed_at, valid_until,
                    certificate_no, certificate_at)
                VALUES (:vehicle, :plate, :hub, :at, :validUntil, 'CORRECTION-CERT', :at)
                """).param("vehicle", vehicle).param("plate", PLATE).param("hub", hub)
                .param("at", time.minusMinutes(1)).param("validUntil", time.plusDays(1)).update();
        // 탐지 신뢰도만 낮으면 OCR 후보는 남아도 통합관리자에게는 아직 알리지 않는다.
        long visit = plateEvent(farm, time, "SUCCESS", "88허9999", 0.25, 0.99, "misread")
                .get("entryId").asLong();
        expectNotifications(controlAdmin, 0);
        expectNotifications(livestockAdmin, 1);

        correctPlate(visit, PLATE).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.judgment").value("FULFILLED"))
                .andExpect(jsonPath("$.data.gateCommand").value("HOLD"));
        expectNotifications(controlAdmin, 0);
        expectNotifications(livestockAdmin, 1);
        assertThat(jdbc.sql("""
                SELECT violation_type IS NULL AND violation_detected_at IS NULL AND review_status = 'NONE'
                FROM vehicle_entry WHERE entry_id = :id
                """).param("id", visit).query(Boolean.class).single()).isTrue();

        correctPlate(visit, "88허9999").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.judgmentReason").value("UNREGISTERED"));
        expectNotifications(controlAdmin, 1);
        // 판정이 같은 정정은 새 알림을 만들지 않는다.
        correctPlate(visit, "88허9998").andExpect(status().isOk());
        expectNotifications(controlAdmin, 1);
        expectNotifications(livestockAdmin, 1);
    }

    @Test
    void rejectionCreatesOneViolationAndOneControlNotificationOnRetry() throws Exception {
        long farm = farm("Rejection Farm");
        String manager = livestockAdmin(farm);
        OffsetDateTime at = OffsetDateTime.now().minusMinutes(5).withNano(0);
        jdbc.sql("""
                INSERT INTO disinfection (vehicle_id, plate_no, facility_id, completed_at, valid_until,
                    certificate_no, certificate_at, destination_facility_id)
                VALUES (:vehicle, :plate, :hub, :at, :until, 'REJECT-CERT', :at, :farm)
                """).param("vehicle", vehicle).param("plate", PLATE).param("hub", hub).param("farm", farm)
                .param("at", at.minusMinutes(1)).param("until", at.plusDays(1)).update();
        long id = plateEvent(farm, at, "SUCCESS", PLATE, 0.98, "rejected").get("entryId").asLong();
        expectNotifications(controlAdmin, 0);
        // 같은 거절 요청을 반복해도 탐지와 관리자 알림은 하나만 등록된다.
        for (int i = 0; i < 2; i++) {
            mvc.perform(patch("/api/livestock/visits/{id}/entry-decision", id)
                    .header(HttpHeaders.AUTHORIZATION, manager).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"decision\":\"REJECTED\",\"reason\":\"합성 사유\"}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.entryResult").value("NOT_ENTERED"));
        }
        mvc.perform(get("/api/biosecurity-violations").param("violationType", "ENTRY_REJECTED")
                .header(HttpHeaders.AUTHORIZATION, controlAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].violationId").value(id))
                .andExpect(jsonPath("$.data.items[0].violationType").value("ENTRY_REJECTED"));
        mvc.perform(get("/api/admin/biosecurity-violations/summary").header(HttpHeaders.AUTHORIZATION, controlAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.byType[3].label").value("진입 거절 차량"))
                .andExpect(jsonPath("$.data.byType[3].count").value(1));
        mvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, controlAdmin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.unreadCount").value(1))
                .andExpect(jsonPath("$.data.items[0].title").value("진입 거절 차량"))
                .andExpect(jsonPath("$.data.items[0].targetId").value(id));
    }

    @Test
    void facilityDecisionIsScopedAndFeedsNextRejudgment() throws Exception {
        long farm = farm("Decision Farm");
        String manager = livestockAdmin(farm);
        long nextFarm = farm("Next Farm");
        long otherManager = jdbc.sql("""
                INSERT INTO user_account (user_name, role, facility_id, phone)
                VALUES ('second-manager-test', 'LIVESTOCK_ADMIN', :facility, '01000009298') RETURNING user_id
                """).param("facility", nextFarm).query(Long.class).single();
        String other = bearer(otherManager, UserRole.LIVESTOCK_ADMIN);
        OffsetDateTime time = OffsetDateTime.now().minusMinutes(5).withNano(0);
        jdbc.sql("""
                INSERT INTO disinfection (vehicle_id, plate_no, facility_id, completed_at, valid_until,
                    certificate_no, certificate_at, destination_facility_id)
                VALUES (:vehicle, :plate, :hub, :at, :validUntil, 'DECISION-CERT', :at, :destination)
                """).param("vehicle", vehicle).param("plate", PLATE).param("hub", hub).param("destination", farm)
                .param("at", time.minusMinutes(1)).param("validUntil", time.plusDays(1)).update();
        long plan = jdbc.sql("""
                INSERT INTO driver_travel_plan (vehicle_id, driver_id, started_at, destination_facility_id)
                SELECT vehicle_id, owner_user_id, :at, :farm FROM vehicle WHERE vehicle_id = :vehicle RETURNING plan_id
                """).param("at", time.minusMinutes(10)).param("vehicle", vehicle).param("farm", farm)
                .query(Long.class).single();
        long visit = plateEvent(farm, time, "SUCCESS", PLATE, 0.98, "decision").get("entryId").asLong();
        long certificate = data(mvc.perform(get("/api/livestock/visits").header(HttpHeaders.AUTHORIZATION, manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].visitId").value(visit))
                .andExpect(jsonPath("$.data.items[0].canDecide").value(true))
                .andReturn()).get("items").get(0).get("certificateId").asLong();
        String path = "/api/livestock/visits/" + visit + "/entry-decision";
        String approval = "{\"decision\":\"APPROVED\",\"reason\":null}";
        String nextPath = "/api/me/vehicles/" + vehicle + "/travel-plan/" + plan + "/next";
        String nextRoute = "{\"destinationFacilityId\":" + nextFarm + "}";
        // 번호판만 인식된 시점에는 이전 필증이 아직 유효하므로 다음 운행을 시작할 수 없다.
        mvc.perform(get("/api/me/travel-plans").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(jsonPath("$.data[0].status").value("ARRIVED"))
                .andExpect(jsonPath("$.data[0].canSelectDestination").value(false));
        mvc.perform(post(nextPath).header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.APPLICATION_JSON).content(nextRoute)).andExpect(status().isConflict());


        mvc.perform(get("/api/livestock/visits").header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(jsonPath("$.data.items").isEmpty());
        mvc.perform(get("/api/livestock/certificates/{id}", certificate).header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(status().isNotFound());
        mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, other)
                .contentType(MediaType.APPLICATION_JSON).content(approval)).andExpect(status().isNotFound());
        mvc.perform(get("/api/livestock/certificates/{id}", certificate).header(HttpHeaders.AUTHORIZATION, manager))
                .andExpect(status().isOk());

        // 같은 이름의 다른 시설로 지정된 필증은 승인할 수 없다.
        jdbc.sql("UPDATE facility SET facility_name = (SELECT facility_name FROM facility WHERE facility_id = :farm)"
                + " WHERE facility_id = :other").param("farm", farm).param("other", nextFarm).update();
        jdbc.sql("UPDATE disinfection SET destination_facility_id = :other WHERE disinfection_id = :id")
                .param("other", nextFarm).param("id", certificate).update();
        mvc.perform(get("/api/livestock/visits").header(HttpHeaders.AUTHORIZATION, manager))
                .andExpect(jsonPath("$.data.items[0].canDecide").value(false))
                .andExpect(jsonPath("$.data.items[0].canApprove").value(false))
                .andExpect(jsonPath("$.data.items[0].approvalBlockedReason").value("목적지 불일치"));
        mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, manager)
                .contentType(MediaType.APPLICATION_JSON).content(approval)).andExpect(status().isConflict());
        mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, manager)
                .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"REJECTED\",\"reason\":\"테스트\"}"))
                .andExpect(status().isConflict());
        assertThat(jdbc.sql("SELECT used_at IS NULL FROM disinfection WHERE disinfection_id = :id")
                .param("id", certificate).query(Boolean.class).single()).isTrue();
        jdbc.sql("UPDATE disinfection SET destination_facility_id = :farm WHERE disinfection_id = :id")
                .param("farm", farm).param("id", certificate).update();

        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, manager)
                    .contentType(MediaType.APPLICATION_JSON).content(approval)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.gateCommand").value("OPEN"))
                    .andExpect(jsonPath("$.data.entryResult").value("ENTERED"));
        }
        mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, manager).contentType(MediaType.APPLICATION_JSON)
                .content("{\"decision\":\"REJECTED\",\"reason\":\"사유\"}")).andExpect(status().isConflict());

        mvc.perform(get("/api/livestock/certificates/{id}", certificate).header(HttpHeaders.AUTHORIZATION, manager))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("USED"));
        mvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].title").value("진입 승인 · 소독필증 사용 완료"));

        mvc.perform(get("/api/me/travel-plans").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].canSelectDestination").value(true));
        mvc.perform(post(nextPath).header(HttpHeaders.AUTHORIZATION, otherDriver)
                .contentType(MediaType.APPLICATION_JSON).content(nextRoute)).andExpect(status().isNotFound());
        mvc.perform(post(nextPath).header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.APPLICATION_JSON).content("{\"destinationFacilityId\":" + hub + "}"))
                .andExpect(status().isBadRequest());
        long nextPlan = data(mvc.perform(post(nextPath).header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.APPLICATION_JSON).content(nextRoute)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.routeFrom").value("Decision Farm"))
                .andExpect(jsonPath("$.data.destinationFacilityId").value(nextFarm))
                .andExpect(jsonPath("$.data.canSelectDestination").value(false))
                .andReturn()).get("planId").asLong();
        assertThat(nextPlan).isNotEqualTo(plan);
        mvc.perform(post(nextPath).header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.APPLICATION_JSON).content(nextRoute)).andExpect(status().isConflict());
        mvc.perform(get("/api/me/travel-plans").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].planId").value(nextPlan))
                .andExpect(jsonPath("$.data[0].canSelectDestination").value(false));
        assertThat(jdbc.sql("SELECT ended_at FROM driver_travel_plan WHERE plan_id = :old")
                .param("old", plan).query(OffsetDateTime.class).single())
                .isEqualTo(jdbc.sql("SELECT started_at FROM driver_travel_plan WHERE plan_id = :next")
                        .param("next", nextPlan).query(OffsetDateTime.class).single());

        JsonNode firstHub = plateEvent(hub, OffsetDateTime.now(), "SUCCESS", PLATE, 0.98, "next-trip-hub");
        mvc.perform(get("/api/hub/plate-recognitions/{id}", firstHub.get("eventId").asLong())
                .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.destinationFacilityId").value(nextFarm));

        // 같은 시설에 다시 도착해도 사용된 필증은 재승인할 수 없다.
        JsonNode repeat = plateEvent(farm, time.plusMinutes(2), "SUCCESS", PLATE, 0.98, "same-farm");
        assertThat(repeat.get("judgmentReason").asString()).isEqualTo("NO_RECORD");
        assertThat(repeat.get("violationType").asString()).isEqualTo("NO_RECORD");
        mvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, controlAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].category").value("VIOLATION"))
                .andExpect(jsonPath("$.data.items[0].title").value("차량 도착 · 소독 이력 없음"));
        mvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].title").value("차량 도착 · 소독 이력 없음"))
                .andExpect(jsonPath("$.data.items[0].severity").value("WARNING"));

        mvc.perform(patch("/api/livestock/visits/{id}/entry-decision", repeat.get("entryId").asLong())
                .header(HttpHeaders.AUTHORIZATION, manager).contentType(MediaType.APPLICATION_JSON).content(approval))
                .andExpect(status().isConflict());

        // 승인으로 기록된 진입 뒤 재소독 없이 다른 시설에 도착한다.
        JsonNode next = plateEvent(nextFarm, OffsetDateTime.now(), "SUCCESS", PLATE, 0.98, "after-approval");
        assertThat(next.get("judgmentReason").asString()).isEqualTo("NO_RECORD");
        assertThat(next.get("violationType").asString()).isEqualTo("NO_RECORD");

        // 목적지에 들어가기 전에 다른 소독 거점이 새 구간을 열어도 선택한 도착지를 유지한다.
        JsonNode reducingHub = plateEvent(otherHub, OffsetDateTime.now(), "SUCCESS", PLATE, 0.98, "next-trip-rewash");
        mvc.perform(get("/api/hub/plate-recognitions/{id}", reducingHub.get("eventId").asLong())
                .header(HttpHeaders.AUTHORIZATION, otherAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.destinationFacilityId").value(nextFarm));
        assertThat(data(complete(reducingHub.get("entryId").asLong(), otherAdmin, """
                {"completedAt":"%s","idempotencyKey":"next-trip-rewash-certificate"}
                """.formatted(OffsetDateTime.now()))).get("destinationFacilityId").asLong()).isEqualTo(nextFarm);
    }

    private ResultActions correctPlate(long visit, String plate) throws Exception {
        return mvc.perform(patch("/api/hub/visits/{visitId}", visit).header(HttpHeaders.AUTHORIZATION, controlAdmin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"plateNumber\":\"%s\"}".formatted(plate)));
    }

    private void expectNotifications(String token, int unread) throws Exception {
        mvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.unreadCount").value(unread));
    }

    private String livestockAdmin(long facility) {
        long id = jdbc.sql("""
                INSERT INTO user_account (user_name, role, facility_id, phone)
                VALUES ('livestock-test', 'LIVESTOCK_ADMIN', :facility, '01000009299') RETURNING user_id
                """).param("facility", facility).query(Long.class).single();
        return bearer(id, UserRole.LIVESTOCK_ADMIN);
    }

    // 농장이 아닌 축산관계시설에도 같은 판정을 적용하는지 확인한다.
    private long livestockFacility(String name) {
        return jdbc.sql("""
                INSERT INTO facility (facility_name, facility_type)
                VALUES (:name, 'LIVESTOCK_FACILITY') RETURNING facility_id
                """).param("name", name).query(Long.class).single();
    }

    @Test
    void unregisteredHubManualDecisionIsScopedAndIdempotent() throws Exception {
        OffsetDateTime time = OffsetDateTime.now().minusMinutes(1).withNano(0);
        JsonNode first = plateEvent(hub, time, "LOW_CONFIDENCE", "88허9999", 0.4, "manual-approval");
        assertThat(first.get("gateCommand").asString()).isEqualTo("HOLD");
        long id = first.get("entryId").asLong();
        String path = "/api/hub/visits/" + id + "/entry-decision";
        String body = """
                {"decision":"APPROVED","reason":"Confirmed"}
                """;
        mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"APPROVED\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, otherAdmin)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
        mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.gateCommand").value("OPEN"))
                .andExpect(jsonPath("$.data.manualDecision").value("APPROVED"))
                .andExpect(jsonPath("$.data.visitPurpose").isEmpty())
                .andExpect(jsonPath("$.data.reason").value("Confirmed"));
        mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        mvc.perform(patch(path).header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content(body.replace("APPROVED", "REJECTED")))
                .andExpect(status().isConflict());
        gate(first, "OPEN", "ENTERED", time.plusSeconds(5));
        mvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.unreadCount").value(1))
                .andExpect(jsonPath("$.data.items[0].category").value("FACILITY"));
        mvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, controlAdmin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.unreadCount").value(0));
        mvc.perform(get("/api/biosecurity-violations").header(HttpHeaders.AUTHORIZATION, controlAdmin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty());

        JsonNode rejected = plateEvent(hub, time.plusSeconds(20), "LOW_CONFIDENCE", "88허0000", 0.4, "manual-rejection");
        long rejectedId = rejected.get("entryId").asLong();
        mvc.perform(patch("/api/hub/visits/{visitId}/entry-decision", rejectedId)
                .header(HttpHeaders.AUTHORIZATION, admin).contentType(MediaType.APPLICATION_JSON)
                .content(body.replace("APPROVED", "REJECTED"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.gateCommand").value("HOLD"))
                .andExpect(jsonPath("$.data.visitPurpose").isEmpty());
        gate(rejected, "HOLD", "NOT_ENTERED", time.plusSeconds(21));
        assertThat(jdbc.sql("SELECT count(*) FROM vehicle WHERE plate_no = '88허0000'").query(Long.class).single())
                .isZero();
    }

    @Test
    void tripsConnectGpsAndFacilityEventsWithoutPreRegistration() throws Exception {
        long farm = farm("Trip Farm");
        String travel = travelBody(hub, farm);
        String path = "/api/me/vehicles/" + vehicle + "/travel-plan";
        mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, driver)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("NOT_STARTED"));
        mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, otherDriver)).andExpect(status().isNotFound());
        JsonNode started = data(mvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.APPLICATION_JSON).content(travel))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("DRIVING")).andReturn());
        long planId = started.get("planId").asLong();
        assertThat(data(mvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.APPLICATION_JSON).content(travel))
                .andExpect(status().isOk()).andReturn()).get("planId").asLong()).isEqualTo(planId);
        OffsetDateTime startedAt = OffsetDateTime.parse(started.get("startedAt").asString());
        gpsPoint(startedAt.minusSeconds(2), "35.1");
        gpsPoint(startedAt, "35.2");
        JsonNode hubEntry = plateEvent(hub, OffsetDateTime.now(), "SUCCESS", PLATE, 0.98, "trip-hub");
        JsonNode farmEntry = plateEvent(farm, OffsetDateTime.now(), "SUCCESS", PLATE, 0.98, "trip-farm");
        mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, driver)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ARRIVED"))
                .andExpect(jsonPath("$.data.departureEntryId").value(hubEntry.get("entryId").asLong()))
                .andExpect(jsonPath("$.data.arrivalEntryId").value(farmEntry.get("entryId").asLong()));

        String tracks = "/api/admin/vehicles/" + vehicle + "/gps-tracks";
        String from = startedAt.minusMinutes(1).toString();
        mvc.perform(get("/api/admin/gps/route-vehicles").param("from", from).param("region", "Test Region")
                .header(HttpHeaders.AUTHORIZATION, controlAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].vehicleId").value(vehicle));
        mvc.perform(get(tracks).param("from", from).param("region", "Test Region")
                .header(HttpHeaders.AUTHORIZATION, controlAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.coordinates.length()").value(1))
                .andExpect(jsonPath("$.data.events.length()").value(2))
                .andExpect(jsonPath("$.data.events[0].eventCode").value("DEPARTURE"))
                .andExpect(jsonPath("$.data.events[1].eventCode").value("ARRIVAL"))
                .andExpect(jsonPath("$.data.events[1].planId").value(planId))
                .andExpect(jsonPath("$.data.coordinates[0].planId").value(planId))
                .andExpect(jsonPath("$.data.trips[0].startLatitude").value(35.2))
                .andExpect(jsonPath("$.data.trips[0].startFacilityName").isEmpty())
                .andExpect(jsonPath("$.data.summary.biosecurityStatus").value("SUSPECTED"));
        mvc.perform(get("/api/admin/gps/route-vehicles").param("from", from).param("region", "No Match")
                .header(HttpHeaders.AUTHORIZATION, controlAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty());
        mvc.perform(get(tracks).param("from", from).param("region", "No Match")
                .header(HttpHeaders.AUTHORIZATION, controlAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.coordinates").isEmpty()).andExpect(jsonPath("$.data.events").isEmpty());

        JsonNode nextHub = plateEvent(otherHub, OffsetDateTime.now(), "SUCCESS", PLATE, 0.98, "next-trip");
        JsonNode next = data(mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("DRIVING"))
                .andExpect(jsonPath("$.data.departureEntryId").value(nextHub.get("entryId").asLong())).andReturn());
        assertThat(next.get("planId").asLong()).isNotEqualTo(planId);
        assertThat(jdbc.sql("SELECT ended_at IS NOT NULL FROM driver_travel_plan WHERE plan_id = :id")
                .param("id", planId).query(Boolean.class).single()).isTrue();
        long secondOwner = jdbc.sql("SELECT user_id FROM user_account WHERE user_name = 'other-driver-test'")
                .query(Long.class).single();
        jdbc.sql("""
                INSERT INTO vehicle (owner_user_id, plate_no, vehicle_type, registered_at)
                VALUES (:owner, '99하0002', 'VT02', now() - interval '1 day')
                """).param("owner", secondOwner).update();
        complete(nextHub.get("entryId").asLong(), otherAdmin, """
                {"destinationFacilityId":%d,"completedAt":"%s","plateNumber":"99하0002","idempotencyKey":"correct-next-trip"}
                """.formatted(defaultDestination, OffsetDateTime.now()));
        mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, driver)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planId").value(planId))
                .andExpect(jsonPath("$.data.status").value("ARRIVED"));
    }

    @Test
    void hubRecognitionStartsTripAtFacilityBeforeGpsArrives() throws Exception {
        jdbc.sql("UPDATE facility SET latitude = 36.601300, longitude = 126.660800 WHERE facility_id = :id")
                .param("id", hub).update();
        OffsetDateTime at = OffsetDateTime.now().minusMinutes(3).withNano(0);
        JsonNode entry = plateEvent(hub, at, "SUCCESS", PLATE, 0.98, "automatic-hub-start");
        String planPath = "/api/me/vehicles/" + vehicle + "/travel-plan";
        JsonNode plan = data(mvc.perform(get(planPath).header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("DRIVING"))
                .andReturn());
        long planId = plan.get("planId").asLong();
        String tracks = "/api/admin/vehicles/" + vehicle + "/gps-tracks";
        MvcResult withoutGps = mvc.perform(get(tracks).param("from", at.minusMinutes(1).toString())
                .header(HttpHeaders.AUTHORIZATION, controlAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.events.length()").value(1))
                .andExpect(jsonPath("$.data.events[0].entryId").value(entry.get("entryId").asLong()))
                .andExpect(jsonPath("$.data.summary.visitedFacilityCount").value(1))
                .andExpect(jsonPath("$.data.trips.length()").value(1))
                .andExpect(jsonPath("$.data.trips[0].planId").value(planId))
                .andExpect(jsonPath("$.data.trips[0].startLatitude").value(36.6013))
                .andExpect(jsonPath("$.data.trips[0].startLongitude").value(126.6608))
                .andReturn();
        JsonNode route = data(withoutGps);
        assertThat(route.get("trips").get(0).get("startedAt").asText())
                .isEqualTo(route.get("events").get(0).get("occurredAt").asText());
        assertThat(route.get("trips").get(0).get("startFacilityName").asText())
                .isEqualTo(route.get("events").get(0).get("facilityName").asText());

        // GPS가 나중에 들어오고 운행이 종료되어도 실제 자동 시작 위치는 거점이다.
        gpsPoint(at.plusMinutes(1), "36.620000");
        mvc.perform(post(planPath + "/" + planId + "/finish").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isOk());
        mvc.perform(get(tracks).param("from", at.minusMinutes(1).toString())
                .header(HttpHeaders.AUTHORIZATION, controlAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.trips[0].startLatitude").value(36.6013))
                .andExpect(jsonPath("$.data.trips[0].endLatitude").value(36.62));
        mvc.perform(get(tracks).param("from", at.plusSeconds(1).toString())
                .header(HttpHeaders.AUTHORIZATION, controlAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.events").isEmpty())
                .andExpect(jsonPath("$.data.trips[0].startedAt").isEmpty())
                .andExpect(jsonPath("$.data.trips[0].startFacilityName").isEmpty())
                .andExpect(jsonPath("$.data.trips[0].endLatitude").value(36.62));
    }

    @Test
    void fallsBackToVisitedFacilityCoordinatesUntilGpsArrives() throws Exception {
        jdbc.sql("""
                UPDATE facility SET latitude = 36.601300, longitude = 126.660800, region = 'Test Region'
                WHERE facility_id = :id
                """).param("id", hub).update();
        jdbc.sql("""
                UPDATE facility SET latitude = 36.815100, longitude = 127.113900, region = 'Test Region'
                WHERE facility_id = :id
                """).param("id", otherHub).update();
        long checkpoint = checkpoint("Trip Checkpoint");
        jdbc.sql("""
                UPDATE facility SET latitude = 36.645000, longitude = 126.660800, region = 'Test Region'
                WHERE facility_id = :id
                """).param("id", checkpoint).update();
        long farm = farm("Fallback Farm");
        jdbc.sql("UPDATE facility SET latitude = 36.691300, longitude = 126.660800 WHERE facility_id = :id")
                .param("id", farm).update();

        String planPath = "/api/me/vehicles/" + vehicle + "/travel-plan";
        JsonNode started = data(mvc.perform(post(planPath).header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.APPLICATION_JSON).content(travelBody(hub, farm)))
                .andExpect(status().isOk()).andReturn());
        long planId = started.get("planId").asLong();
        OffsetDateTime startedAt = OffsetDateTime.parse(started.get("startedAt").asString()).minusMinutes(10);
        jdbc.sql("UPDATE driver_travel_plan SET started_at = :at WHERE plan_id = :id")
                .param("at", startedAt).param("id", planId).update();
        // 운행 시작 전 방문은 폴백 좌표에서 제외되어야 한다.
        plateEvent(checkpoint, startedAt.minusMinutes(5), "SUCCESS", PLATE, 0.98, "fallback-before");
        plateEvent(hub, startedAt.plusMinutes(1), "SUCCESS", PLATE, 0.98, "fallback-hub");
        plateEvent(checkpoint, startedAt.plusMinutes(5), "SUCCESS", PLATE, 0.98, "fallback-checkpoint");
        plateEvent(farm, startedAt.plusMinutes(10), "SUCCESS", PLATE, 0.98, "fallback-farm");

        String tracks = "/api/admin/vehicles/" + vehicle + "/gps-tracks";
        String from = startedAt.minusMinutes(10).toString();
        mvc.perform(get("/api/admin/gps/route-vehicles").param("from", from).param("region", "Test Region")
                .header(HttpHeaders.AUTHORIZATION, controlAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].vehicleId").value(vehicle));
        MvcResult fallbackResult = mvc.perform(get(tracks).param("from", from).param("region", "Test Region")
                .header(HttpHeaders.AUTHORIZATION, controlAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.coordinates.length()").value(3))
                .andExpect(jsonPath("$.data.coordinates[0].latitude").value(36.6013))
                .andExpect(jsonPath("$.data.coordinates[0].gpsRecorded").value(false))
                .andExpect(jsonPath("$.data.coordinates[0].planId").value(planId))
                .andExpect(jsonPath("$.data.coordinates[1].latitude").value(36.645))
                .andExpect(jsonPath("$.data.coordinates[1].planId").value(planId))
                .andExpect(jsonPath("$.data.coordinates[2].latitude").value(36.6913))
                .andExpect(jsonPath("$.data.coordinates[2].planId").value(planId))
                .andExpect(jsonPath("$.data.summary.totalDurationMin").value(9))
                .andExpect(jsonPath("$.data.events[1].planId").value(planId))
                .andExpect(jsonPath("$.data.events[2].planId").value(planId))
                .andExpect(jsonPath("$.data.events[3].planId").value(planId))
                .andReturn();
        assertThat(data(fallbackResult).get("summary").get("totalDistanceKm").asDouble()).isBetween(9.5, 10.5);

        // 실제 GPS가 수신되면 해당 운행은 시설 폴백 대신 실제 GPS 좌표를 사용한다.
        gpsPoint(startedAt.plusMinutes(2), "36.620000");
        mvc.perform(get(tracks).param("from", from).param("region", "Test Region")
                .header(HttpHeaders.AUTHORIZATION, controlAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.coordinates.length()").value(1))
                .andExpect(jsonPath("$.data.coordinates[0].latitude").value(36.62))
                .andExpect(jsonPath("$.data.coordinates[0].gpsRecorded").value(true))
                .andExpect(jsonPath("$.data.coordinates[0].planId").value(planId));

        // 다음 운행에 GPS가 없으면 이전 운행의 실제 GPS와 다음 운행의 시설 폴백이 함께 반환된다.
        plateEvent(otherHub, OffsetDateTime.now(), "SUCCESS", PLATE, 0.98, "fallback-next-hub");
        long nextPlanId = data(mvc.perform(get(planPath).header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isOk()).andReturn()).get("planId").asLong();
        mvc.perform(get(tracks).param("from", from).param("region", "Test Region")
                .header(HttpHeaders.AUTHORIZATION, controlAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.coordinates.length()").value(2))
                .andExpect(jsonPath("$.data.coordinates[0].planId").value(planId))
                .andExpect(jsonPath("$.data.coordinates[0].latitude").value(36.62))
                .andExpect(jsonPath("$.data.coordinates[1].planId").value(nextPlanId))
                .andExpect(jsonPath("$.data.coordinates[1].gpsRecorded").value(false))
                .andExpect(jsonPath("$.data.coordinates[1].latitude").value(36.8151));
    }

    private String travelBody(long origin, long destination) {
        return "{\"originFacilityId\":%d,\"destinationFacilityId\":%d}".formatted(origin, destination);
    }

    private long farm(String name) {
        return jdbc.sql("""
                INSERT INTO facility (facility_name, facility_type, facility_subtype, region)
                VALUES (:name, 'LIVESTOCK_FACILITY', 'FARM', 'Test Region') RETURNING facility_id
                """).param("name", name).query(Long.class).single();
    }

    private void gate(JsonNode event, String command, String result, OffsetDateTime at) throws Exception {
        mvc.perform(post("/internal/plate-events/{event}/gate-results", event.get("eventId").asLong())
                .header("X-Service-Key", KEY).contentType(MediaType.APPLICATION_JSON).content("""
                        {"gateCommand":"%s","entryResult":"%s","occurredAt":"%s"}
                        """.formatted(command, result, at))).andExpect(status().isOk());
    }

    private void gpsPoint(OffsetDateTime at, String latitude) throws Exception {
        mvc.perform(post("/internal/gps-tracks").header("X-GPS-API-Key", GPS_KEY)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"vehicleId":%d,"latitude":%s,"longitude":128.1,"recordedAt":"%s"}
                        """.formatted(vehicle, latitude, at))).andExpect(status().isCreated());
    }

    private JsonNode plateEvent(long facility, OffsetDateTime at, String result, String plate, double ocrConfidence,
            String key) throws Exception {
        return plateEvent(facility, at, result, plate, 0.95, ocrConfidence, key);
    }

    private JsonNode plateEvent(long facility, OffsetDateTime at, String result, String plate,
            double detectionConfidence, double ocrConfidence, String key) throws Exception {
        return data(ingest("""
                {"facilityId":%d,"cameraCode":"mock-camera","detectedAt":"%s","recognitionResult":"%s",
                 "plateNumber":%s,"detectionConfidence":%s,"ocrConfidence":%s,"eventKey":"%s"}
                """.formatted(facility, at, result, plate == null ? "null" : "\"" + plate + "\"",
                detectionConfidence, ocrConfidence, key)));
    }

    private long checkpoint(String name) {
        return jdbc.sql("""
                INSERT INTO facility (facility_name, facility_type)
                VALUES (:name, 'CHECKPOINT') RETURNING facility_id
                """).param("name", name).query(Long.class).single();
    }

    @Test
    void issuanceFillsTheRouteOfAnAutomaticallyStartedVisit() throws Exception {
        JsonNode event = plateEvent(hub, OffsetDateTime.now().minusSeconds(3), "SUCCESS", PLATE, 0.98,
                "unplanned-hub-visit");
        long visitId = event.get("entryId").asLong();
        long eventId = event.get("eventId").asLong();
        mvc.perform(get("/api/hub/plate-recognitions/{id}", eventId).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.startedWithoutRoute").value(true))
                .andExpect(jsonPath("$.data.destinationFacilityId").isEmpty());
        long planId = data(mvc.perform(get("/api/me/travel-plans").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].departureEntryId").value(visitId))
                .andExpect(jsonPath("$.data[0].destinationFacilityId").isEmpty())
                .andReturn()).get(0).get("planId").asLong();
        String payload = """
                {"destinationFacilityId":%d,"completedAt":"%s","idempotencyKey":"fill-unplanned-route"}
                """.formatted(defaultDestination, OffsetDateTime.now());
        // 응답을 잃어 재시도해도 같은 운행과 필증에 남는다.
        long issued = data(complete(visitId, admin, payload)).get("certificateId").asLong();
        assertThat(data(complete(visitId, admin, payload)).get("certificateId").asLong()).isEqualTo(issued);
        mvc.perform(get("/api/me/travel-plans").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].planId").value(planId))
                .andExpect(jsonPath("$.data[0].routeFrom").value("시험 거점"))
                .andExpect(jsonPath("$.data[0].routeTo").value("합성 농가"))
                .andExpect(jsonPath("$.data[0].destinationFacilityId").value(defaultDestination))
                .andExpect(jsonPath("$.data[0].startedWithoutRoute").value(true));
    }

    @Test
    void driverPlanFillsCertificate() throws Exception {
        String start = "/api/me/vehicles/" + vehicle + "/travel-plan";
        long destination = farm("합성 목적지");
        String route = travelBody(hub, destination);
        mvc.perform(get("/api/hub/disinfection-certificates/destinations").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].facilityId").value(org.hamcrest.Matchers.hasItem((int) destination)));
        mvc.perform(post(start).header(HttpHeaders.AUTHORIZATION, otherDriver)
                .contentType(MediaType.APPLICATION_JSON).content(route)).andExpect(status().isNotFound());
        mvc.perform(post(start).header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content(route)).andExpect(status().isForbidden());
        long planId = data(mvc.perform(post(start).header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.APPLICATION_JSON).content(route)).andExpect(status().isOk())
                .andReturn()).get("planId").asLong();
        mvc.perform(post(start).header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.APPLICATION_JSON).content(route)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planId").value(planId));
        mvc.perform(get("/api/me/travel-plans").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].planId").value(planId));
        JsonNode hubVisit = plateEvent(hub, OffsetDateTime.now(), "SUCCESS", PLATE, 0.98,
                "travel-plan-visit");
        long visit = hubVisit.get("entryId").asLong();
        mvc.perform(get("/api/hub/plate-recognitions/{id}", hubVisit.get("eventId").asLong())
                .header(HttpHeaders.AUTHORIZATION, admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.routeFrom").value("시험 거점"))
                .andExpect(jsonPath("$.data.startedWithoutRoute").value(false))
                .andExpect(jsonPath("$.data.destinationFacilityId").value(destination))
                .andExpect(jsonPath("$.data.routeTo").value("합성 목적지"));
        mvc.perform(completionRequest(visit, admin, """
                {"completedAt":"%s","destinationFacilityId":%d,"idempotencyKey":"invalid-destination"}
                """.formatted(OffsetDateTime.now(), hub))).andExpect(status().isBadRequest());
        long certificate = data(complete(visit, admin, """
                {"completedAt":"%s","idempotencyKey":"travel-plan-certificate"}
                """.formatted(OffsetDateTime.now()))).get("certificateId").asLong();
        jdbc.sql("UPDATE facility SET facility_name = '변경된 합성 목적지' WHERE facility_id = :id")
                .param("id", destination).update();
        mvc.perform(get("/api/me/travel-plans").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(jsonPath("$.data[0].destinationFacilityId").value(destination))
                .andExpect(jsonPath("$.data[0].routeTo").value("변경된 합성 목적지"));
        mvc.perform(get("/api/admin/disinfection-certificates/{id}", certificate)
                .header(HttpHeaders.AUTHORIZATION, controlAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.routeTo").value("변경된 합성 목적지"))
                .andExpect(jsonPath("$.data.maskedDriverPhone").value("010-****-0000"));
        String personal = "/api/admin/disinfection-certificates/" + certificate + "/personal-information";
        mvc.perform(get(personal).header(HttpHeaders.AUTHORIZATION, admin)).andExpect(status().isForbidden());
        mvc.perform(get(personal).header(HttpHeaders.AUTHORIZATION, driver)).andExpect(status().isForbidden());
        mvc.perform(get(personal).header(HttpHeaders.AUTHORIZATION, controlAdmin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.driverName").value("owner-test"))
                .andExpect(jsonPath("$.data.driverPhone").value("01000000000"));

        String finish = start + "/" + planId + "/finish";
        mvc.perform(post(finish).header(HttpHeaders.AUTHORIZATION, otherDriver)).andExpect(status().isNotFound());
        mvc.perform(post(finish).header(HttpHeaders.AUTHORIZATION, driver)).andExpect(status().isOk());
        mvc.perform(post(finish).header(HttpHeaders.AUTHORIZATION, driver)).andExpect(status().isOk());
        mvc.perform(get("/api/me/travel-plans").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    void completedTripKeepsBothTimesWithoutGps() throws Exception {
        String start = "/api/me/vehicles/" + vehicle + "/travel-plan";
        long planId = data(mvc.perform(post(start).header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.APPLICATION_JSON).content(travelBody(hub, farm("Test Farm"))))
                .andExpect(status().isOk()).andReturn()).get("planId").asLong();
        mvc.perform(post(start + "/" + planId + "/finish").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isOk());

        String from = OffsetDateTime.now().minusMinutes(1).toString();
        mvc.perform(get("/api/admin/gps/route-vehicles").param("from", from)
                .header(HttpHeaders.AUTHORIZATION, controlAdmin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].vehicleId").value(vehicle));
        mvc.perform(get("/api/admin/vehicles/{id}/gps-tracks", vehicle).param("from", from)
                .header(HttpHeaders.AUTHORIZATION, controlAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.trips[0].startedAt").isNotEmpty())
                .andExpect(jsonPath("$.data.trips[0].endedAt").isNotEmpty())
                .andExpect(jsonPath("$.data.trips[0].startLatitude").isEmpty())
                .andExpect(jsonPath("$.data.trips[0].endLatitude").isEmpty());
    }

    @Test
    void driverGpsRequiresOwnedActiveTripAndRemainsInRouteHistory() throws Exception {
        String start = "/api/me/vehicles/" + vehicle + "/travel-plan";
        long planId = data(mvc.perform(post(start).header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.APPLICATION_JSON).content(travelBody(hub, farm("Gps Farm"))))
                .andExpect(status().isOk()).andReturn()).get("planId").asLong();
        OffsetDateTime startedAt = OffsetDateTime.now().minusSeconds(10).withNano(0);
        jdbc.sql("UPDATE driver_travel_plan SET started_at = :at WHERE plan_id = :id")
                .param("at", startedAt).param("id", planId).update();
        String endpoint = "/api/me/travel-plans/" + planId + "/gps-tracks";
        OffsetDateTime recordedAt = startedAt.plusSeconds(2);
        String point = """
                {"vehicleId":%d,"latitude":35.2,"longitude":128.2,"recordedAt":"%s","speedKmh":36}
                """.formatted(vehicle, recordedAt);

        mvc.perform(post(endpoint).contentType(MediaType.APPLICATION_JSON).content(point))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(endpoint).header(HttpHeaders.AUTHORIZATION, controlAdmin)
                .contentType(MediaType.APPLICATION_JSON).content(point)).andExpect(status().isForbidden());
        mvc.perform(post(endpoint).header(HttpHeaders.AUTHORIZATION, otherDriver)
                .contentType(MediaType.APPLICATION_JSON).content(point)).andExpect(status().isNotFound());
        mvc.perform(post(endpoint).header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.APPLICATION_JSON).content(point)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.speedKmh").value(36));
        mvc.perform(post(endpoint).header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.APPLICATION_JSON).content(point)).andExpect(status().isOk());
        String secondPoint = """
                {"vehicleId":%d,"latitude":35.3,"longitude":128.3,"recordedAt":"%s","speedKmh":42}
                """.formatted(vehicle, startedAt.plusSeconds(6));
        mvc.perform(post(endpoint).header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.APPLICATION_JSON).content(secondPoint)).andExpect(status().isOk());

        // 운행 중에는 시작 GPS만 포함되고 종료 위치는 아직 생성되지 않는다.
        JsonNode runningHistory = data(mvc.perform(get("/api/admin/vehicles/" + vehicle + "/gps-tracks")
                .header(HttpHeaders.AUTHORIZATION, controlAdmin)
                .param("from", recordedAt.minusMinutes(1).toString())
                .param("to", recordedAt.plusMinutes(1).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.trips.length()").value(1))
                .andExpect(jsonPath("$.data.trips[0].planId").value(planId))
                .andExpect(jsonPath("$.data.trips[0].startLatitude").value(35.2))
                .andExpect(jsonPath("$.data.trips[0].startLongitude").value(128.2))
                .andExpect(jsonPath("$.data.trips[0].endedAt").isEmpty()).andReturn());
        // 첫 GPS 시각이 늦어도 시작 행은 운행을 시작한 시각을 사용한다.
        assertThat(OffsetDateTime.parse(runningHistory.get("trips").get(0).get("startedAt").asString()))
                .isEqualTo(startedAt);

        mvc.perform(post(start + "/" + planId + "/finish").header(HttpHeaders.AUTHORIZATION, driver))
                .andExpect(status().isOk());
        mvc.perform(post(endpoint).header(HttpHeaders.AUTHORIZATION, driver)
                .contentType(MediaType.APPLICATION_JSON).content(point)).andExpect(status().isConflict());
        mvc.perform(get("/api/admin/vehicles/" + vehicle + "/gps-tracks")
                .header(HttpHeaders.AUTHORIZATION, controlAdmin)
                .param("from", recordedAt.minusMinutes(1).toString())
                .param("to", recordedAt.plusMinutes(1).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.coordinates.length()").value(2))
                .andExpect(jsonPath("$.data.coordinates[0].latitude").value(35.2))
                .andExpect(jsonPath("$.data.coordinates[0].planId").value(planId))
                .andExpect(jsonPath("$.data.trips.length()").value(1))
                .andExpect(jsonPath("$.data.trips[0].startLatitude").value(35.2))
                .andExpect(jsonPath("$.data.trips[0].startLongitude").value(128.2))
                .andExpect(jsonPath("$.data.trips[0].endedAt").isNotEmpty())
                .andExpect(jsonPath("$.data.trips[0].endLatitude").value(35.3))
                .andExpect(jsonPath("$.data.trips[0].endLongitude").value(128.3));
    }

    @Test
    void recordsGpsCoordinatesAndReturnsOriginalReceiptForRetry() throws Exception {
        String endpoint = "/internal/gps-tracks";
        OffsetDateTime recorded = OffsetDateTime.now().minusMinutes(3).withNano(0);
        jdbc.sql("""
                INSERT INTO driver_travel_plan (vehicle_id, driver_id, route_from, destination_facility_id, started_at)
                SELECT vehicle_id, owner_user_id, '합성 출발지', :destination, :at FROM vehicle WHERE vehicle_id = :id
                """).param("id", vehicle).param("destination", defaultDestination).param("at", recorded.minusMinutes(1)).update();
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
        long visit = plateEvent(hub, OffsetDateTime.now().minusSeconds(5), "SUCCESS", PLATE, 0.98,
                "boundary-event-" + offsetSeconds).get("entryId").asLong();
        OffsetDateTime attemptedAt = jdbc.sql("SELECT attempted_at FROM vehicle_entry WHERE entry_id = :id")
                .param("id", visit).query(OffsetDateTime.class).single();
        String payload = """
                {"destinationFacilityId":%d,"completedAt":"%s","idempotencyKey":"boundary-test"}
                """.formatted(defaultDestination, attemptedAt.plusSeconds(offsetSeconds));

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
    void completionCorrectsPlateFillsOwnerContactAndBlocksUnapprovedUnregistered() throws Exception {
        OffsetDateTime time = OffsetDateTime.now().minusMinutes(1).withNano(0);
        String wrongPlate = "88허9999";
        String event = """
                {"facilityId":%d,"cameraCode":"mock-camera","detectedAt":"%s","recognitionResult":"SUCCESS",
                 "plateNumber":"%s","detectionConfidence":0.98,"ocrConfidence":0.98,"eventKey":"owner-contact-event"}
                """.formatted(hub, time, wrongPlate);
        JsonNode first = data(ingest(event));
        long recognitionId = first.get("eventId").asLong();
        long visitId = first.get("entryId").asLong();
        long duplicateId = data(ingest(event.replace("owner-contact-event", "owner-contact-duplicate")))
                .get("eventId").asLong();

        // 미등록 차량은 승인 없이 발급할 수 없다.
        mvc.perform(completionRequest(visitId, admin, """
                {"destinationFacilityId":%d,"completedAt":"%s","idempotencyKey":"unapproved-unregistered"}
                """.formatted(defaultDestination, OffsetDateTime.now()))).andExpect(status().isConflict());

        // 발급 시 등록 차량 번호판으로 정정하면 소유자 연락처·차종이 자동 반영되고 인식 이력에도 정정 번호판이 표시된다.
        String completionPayload = """
                {"destinationFacilityId":%d,"completedAt":"%s","plateNumber":"%s","routeFrom":"합성 출발지","idempotencyKey":"owner-contact-cert"}
                """.formatted(defaultDestination, OffsetDateTime.now(), PLATE);
        long certificateId = data(complete(visitId, admin, completionPayload)).get("certificateId").asLong();
        assertThat(data(complete(visitId, admin, completionPayload)).get("certificateId").asLong())
                .isEqualTo(certificateId);
        mvc.perform(completionRequest(visitId, admin, completionPayload.replace("합성 출발지", "다른 출발지")))
                .andExpect(status().isConflict());

        mvc.perform(get("/api/hub/plate-recognitions/{id}", recognitionId).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recognizedPlate").value(wrongPlate))
                .andExpect(jsonPath("$.data.correctedPlate").value(PLATE))
                .andExpect(jsonPath("$.data.plateNumber").value(PLATE))
                .andExpect(jsonPath("$.data.registered").value(true))
                .andExpect(jsonPath("$.data.certificateId").value(certificateId))
                .andExpect(jsonPath("$.data.vehicleCategory").value("VT01"))
                .andExpect(jsonPath("$.data.maskedDriverName").value("o**"))
                .andExpect(jsonPath("$.data.maskedDriverPhone").value("010-****-0000"));
        mvc.perform(get("/api/hub/plate-recognitions/{id}", duplicateId).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recognizedPlate").value(wrongPlate))
                .andExpect(jsonPath("$.data.correctedPlate").value(PLATE))
                .andExpect(jsonPath("$.data.plateNumber").value(PLATE))
                .andExpect(jsonPath("$.data.registered").value(true))
                .andExpect(jsonPath("$.data.visitId").value(visitId))
                .andExpect(jsonPath("$.data.certificateId").value(certificateId));
        mvc.perform(get("/api/hub/plate-events").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.events.length()").value(2))
                .andExpect(jsonPath("$.data.events[0].plateNumber").value(PLATE))
                .andExpect(jsonPath("$.data.events[1].plateNumber").value(PLATE));
        mvc.perform(get("/api/hub/visits").header(HttpHeaders.AUTHORIZATION, admin).param("plateNumber", PLATE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].plateNumber").value(PLATE))
                .andExpect(jsonPath("$.data.items[0].certificateId").value(certificateId));
        mvc.perform(get("/api/hub/visits").header(HttpHeaders.AUTHORIZATION, admin).param("plateNumber", wrongPlate))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageInfo.totalElements").value(0));

        mvc.perform(get("/api/hub/disinfection-certificates/{id}", certificateId)
                .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.vehicleType").value("VT01"))
                .andExpect(jsonPath("$.data.routeFrom").value("합성 출발지"))
                .andExpect(jsonPath("$.data.maskedDriverName").value("o**"))
                .andExpect(jsonPath("$.data.maskedDriverPhone").value("010-****-0000"));
    }

    @Test
    void correctsPlateBeforeDecisionAndCertificateAndBlocksInvalidOrLockedStates() throws Exception {
        OffsetDateTime time = OffsetDateTime.now().minusMinutes(1).withNano(0);
        String wrongPlate = "88허9998";
        JsonNode first = plateEvent(hub, time, "SUCCESS", wrongPlate, 0.98, "plate-correction-event");
        long recognitionId = first.get("eventId").asLong();
        long visitId = first.get("entryId").asLong();
        long duplicateId = plateEvent(hub, time.plusSeconds(1), "SUCCESS", wrongPlate, 0.98,
                "plate-correction-duplicate").get("eventId").asLong();

        // 타 시설 관리자는 번호판 정정을 수행할 수 없다.
        mvc.perform(post("/api/hub/visits").header(HttpHeaders.AUTHORIZATION, otherAdmin)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"facilityId":%d,"recognitionId":%d,"plateNumber":"%s"}
                        """.formatted(hub, recognitionId, PLATE)))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/hub/visits/{id}", visitId).header(HttpHeaders.AUTHORIZATION, otherAdmin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"plateNumber\":\"" + PLATE + "\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(patch("/api/hub/visits/{id}", visitId).header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"plateNumber\":\"invalid\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PLATE_NUMBER"));

        // 중복 인식 ID로도 POST /api/hub/visits 번호판 정정이 가능하며 공백을 정규화하고 등록 차량으로 재판정한다.
        mvc.perform(post("/api/hub/visits").header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"facilityId":%d,"recognitionId":%d,"plateNumber":"99하 0000"}
                        """.formatted(hub, duplicateId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.visitId").value(visitId))
                .andExpect(jsonPath("$.data.plateNumber").value(PLATE))
                .andExpect(jsonPath("$.data.correctedPlate").value(PLATE))
                .andExpect(jsonPath("$.data.registered").value(true))
                .andExpect(jsonPath("$.data.gateCommand").value("OPEN"));

        // 원본 인식 번호로 되돌리면 correctedPlate가 비워진다.
        mvc.perform(patch("/api/hub/visits/{id}", visitId).header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"plateNumber\":\"" + wrongPlate + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.plateNumber").value(wrongPlate))
                .andExpect(jsonPath("$.data.correctedPlate").isEmpty())
                .andExpect(jsonPath("$.data.registered").value(false));

        // 다시 등록 차량으로 정정 후 필증을 발급하면 이후 번호판 변경은 차단된다.
        mvc.perform(patch("/api/hub/visits/{id}", visitId).header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"plateNumber\":\"" + PLATE + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.registered").value(true));
        complete(visitId, admin, """
                {"destinationFacilityId":%d,"completedAt":"%s","idempotencyKey":"plate-correction-cert"}
                """.formatted(defaultDestination, OffsetDateTime.now()));
        mvc.perform(patch("/api/hub/visits/{id}", visitId).header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"plateNumber\":\"" + wrongPlate + "\"}"))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/hub/visits").header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"facilityId":%d,"recognitionId":%d,"plateNumber":"%s"}
                        """.formatted(hub, recognitionId, wrongPlate)))
                .andExpect(status().isConflict());

        // 인식 실패 후 번호판을 직접 입력하면 방문이 생성되고, 승인 후 다른 번호로 변경은 차단된다.
        JsonNode failed = plateEvent(hub, time.plusSeconds(20), "FAIL", null, 0.0, "plate-correction-fail");
        long failedRecId = failed.get("eventId").asLong();
        assertThat(failed.path("entryId").isNull()).isTrue();
        String unregisteredPlate = "77허7777";
        long failedVisitId = data(mvc.perform(post("/api/hub/visits").header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"facilityId":%d,"recognitionId":%d,"plateNumber":"%s"}
                        """.formatted(hub, failedRecId, unregisteredPlate)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.plateNumber").value(unregisteredPlate))
                .andExpect(jsonPath("$.data.registered").value(false)).andReturn()).get("visitId").asLong();
        assertThat(failedVisitId).isPositive();
        assertThat(jdbc.sql("SELECT entry_id FROM vehicle_entry WHERE recognition_id = :id")
                .param("id", failedRecId).query(Long.class).single()).isEqualTo(failedVisitId);
        assertThat(plateEvent(hub, time.plusSeconds(20), "FAIL", null, 0.0, "plate-correction-fail")
                .get("entryId").asLong()).isEqualTo(failedVisitId);
        mvc.perform(patch("/api/hub/visits/{id}/entry-decision", failedVisitId)
                .header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"APPROVED\",\"reason\":\"현장 확인\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.manualDecision").value("APPROVED"));
        mvc.perform(patch("/api/hub/visits/{id}", failedVisitId).header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"plateNumber\":\"" + PLATE + "\"}"))
                .andExpect(status().isConflict());
        // 동일 번호로의 재확인(발급 직전 기존 화면 요청)은 통과하고 필증 발급이 가능하다.
        mvc.perform(post("/api/hub/visits").header(HttpHeaders.AUTHORIZATION, admin)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"facilityId":%d,"recognitionId":%d,"plateNumber":"%s","routeFrom":"출발지","routeTo":"도착지"}
                        """.formatted(hub, failedRecId, unregisteredPlate)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.visitId").value(failedVisitId));
        String unregisteredCompletion = """
                {"destinationFacilityId":%d,"completedAt":"%s","driverName":" 홍길동 ","driverPhone":"010-1234-5678",
                 "vehicleType":" 개인 화물 ","routeFrom":"시험 거점","destinationFacilityId":%d,
                 "disinfectionNote":"차량 외부 소독","idempotencyKey":"plate-correction-fail-cert"}
                """.formatted(defaultDestination, OffsetDateTime.now(), defaultDestination);
        long unregisteredCertId = data(complete(failedVisitId, admin, unregisteredCompletion))
                .get("certificateId").asLong();
        assertThat(data(complete(failedVisitId, admin, unregisteredCompletion)).get("certificateId").asLong())
                .isEqualTo(unregisteredCertId);
        mvc.perform(completionRequest(failedVisitId, admin, unregisteredCompletion.replace("홍길동", "김철수")))
                .andExpect(status().isConflict());
        assertThat(jdbc.sql("""
                SELECT driver_name, driver_phone, vehicle_type, route_from, destination_facility_id, disinfection_note
                FROM disinfection WHERE disinfection_id = :id
                """).param("id", unregisteredCertId).query().singleRow())
                .containsEntry("driver_name", "홍길동")
                .containsEntry("driver_phone", "010-1234-5678")
                .containsEntry("vehicle_type", "개인 화물")
                .containsEntry("route_from", "시험 거점")
                .containsEntry("destination_facility_id", defaultDestination)
                .containsEntry("disinfection_note", "차량 외부 소독");
        mvc.perform(get("/api/hub/disinfection-certificates/{id}", unregisteredCertId)
                .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.maskedDriverName").value("홍**"))
                .andExpect(jsonPath("$.data.maskedDriverPhone").value("010-****-5678"))
                .andExpect(jsonPath("$.data.vehicleType").value("개인 화물"))
                .andExpect(jsonPath("$.data.routeFrom").value("시험 거점"))
                .andExpect(jsonPath("$.data.routeTo").value("합성 농가"));
        mvc.perform(get("/api/admin/disinfection-certificates/{id}/personal-information", unregisteredCertId)
                .header(HttpHeaders.AUTHORIZATION, controlAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.driverName").value("홍길동"))
                .andExpect(jsonPath("$.data.driverPhone").value("010-1234-5678"));
        mvc.perform(get("/api/hub/plate-recognitions/{id}", failedRecId)
                .header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.maskedDriverName").value("홍**"))
                .andExpect(jsonPath("$.data.maskedDriverPhone").value("010-****-5678"))
                .andExpect(jsonPath("$.data.vehicleCategory").value("개인 화물"));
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
                    // Uvicorn과 같이 HTTP/2 업그레이드를 지원하지 않는 현장 서버를 모의한다.
                    if (exchange.getRequestHeaders().containsKey("Upgrade")) {
                        exchange.sendResponseHeaders(400, -1);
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
                    } else if (path.endsWith("/61/plate-recognitions") && exchange.getRequestMethod().equals("POST")) {
                        data = """
                                {"status":"SUCCESS","plateNumber":"%s",
                                 "detectionConfidence":0.91,"ocrConfidence":0.96,
                                 "detectedAt":"%s","eventKey":"manual-confidence-test"}
                                """.formatted(PLATE, OffsetDateTime.now().minusSeconds(1));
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
