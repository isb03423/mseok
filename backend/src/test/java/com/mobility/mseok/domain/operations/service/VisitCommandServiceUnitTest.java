package com.mobility.mseok.domain.operations.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.ApplicationEventPublisher;

import com.mobility.mseok.domain.operations.dto.OperationRequests.EntryResult;
import com.mobility.mseok.domain.operations.dto.OperationRequests.GateCommand;
import com.mobility.mseok.domain.operations.dto.OperationRequests.GateResult;
import com.mobility.mseok.domain.operations.dto.OperationRequests.PlateCorrection;
import com.mobility.mseok.domain.operations.dto.OperationRequests.PlateEvent;
import com.mobility.mseok.domain.operations.dto.OperationRequests.RecognitionResult;
import com.mobility.mseok.domain.operations.repository.OperationRepository;
import com.mobility.mseok.domain.operations.service.EntryJudgment.Disinfection;
import com.mobility.mseok.domain.operations.service.VisitCommandService.Policy;
import com.mobility.mseok.domain.vehicle.service.DriverTravelPlanService;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.security.FacilityAccess.Scope;

/** DB 없이 시설 유형별 저장 값과 알림을 확인한다. SQL 자체는 통합 테스트에서 검증한다. */
class VisitCommandServiceUnitTest {

    private static final String LIVESTOCK = "LIVESTOCK_FACILITY";
    private static final String HUB = "DISINFECTION_HUB";
    private static final String CHECKPOINT = "CHECKPOINT";
    private static final String PLATE = "99하0000";
    private static final long FACILITY = 3L;
    private static final long ENTRY = 100L;
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-23T12:00:00+09:00");
    private static final OffsetDateTime AT = NOW.minusMinutes(1);
    private static final Scope CONTROL = new Scope(1L, null);

    private final OperationRepository db = mock(OperationRepository.class);
    private final DriverTravelPlanService travelPlans = mock(DriverTravelPlanService.class);
    private final VisitCommandService service = new VisitCommandService(db,
            Clock.fixed(NOW.toInstant(), ZoneOffset.UTC), mock(ApplicationEventPublisher.class), travelPlans);

    private final Map<String, Object> state = new HashMap<>();
    private final List<Map<String, ?>> notifications = new ArrayList<>();
    private final List<String> updates = new ArrayList<>();
    private Map<String, ?> savedEntry;
    private String facilityType;
    private Long replay;
    private Long vehicle;
    private Disinfection disinfection;

    @BeforeEach
    void stubRepository() {
        when(db.one(anyString(), anyMap())).thenAnswer(call -> {
            String sql = call.getArgument(0);
            Map<String, ?> params = call.getArgument(1);
            if (sql.contains("INSERT INTO vehicle_entry")) {
                savedEntry = params;
                return Map.of("entry_id", ENTRY);
            }
            if (sql.contains("INSERT INTO notification")) {
                notifications.add(params);
                return Map.of("notification_id", (long) notifications.size());
            }
            if (sql.contains("INSERT INTO plate_recognition")) {
                return Map.of("recognition_id", 50L);
            }
            if (sql.contains("SELECT facility_type")) {
                return Map.of("facility_type", facilityType);
            }
            return new HashMap<>(state);
        });
        when(db.optional(anyString(), anyMap(), any())).thenAnswer(call -> {
            String sql = call.getArgument(0);
            if (sql.contains("event_key")) {
                return replay;
            }
            if (sql.contains("FROM judgment_policy")) {
                return new Policy(1L, 24, 72, new BigDecimal("0.5"), new BigDecimal("0.8"), 10);
            }
            if (sql.contains("FROM vehicle WHERE")) {
                return vehicle;
            }
            if (sql.contains("FROM disinfection")) {
                return disinfection;
            }
            if (sql.contains("FROM vehicle_entry e JOIN facility") && !CHECKPOINT.equals(facilityType)) {
                throw new AssertionError("통제초소만 위험시설 방문을 조회합니다.");
            }
            return null;
        });
        when(db.update(anyString(), anyMap())).thenAnswer(call -> {
            String sql = call.getArgument(0);
            updates.add(sql);
            if (sql.contains("judgment_reason = :reason")) {
                savedEntry = call.getArgument(1);
            }
            return 1;
        });
    }

    @Test
    void holdsValidVehicleAtLivestockFacilityAndNotifiesManagerOnly() {
        facilityType = LIVESTOCK;
        registeredWithCertificate(AT.plusHours(1));

        service.ingest(event(RecognitionResult.SUCCESS, PLATE));

        assertEntry("DISINFECT_OK", "HOLD", null);
        assertThat(notifications).singleElement().satisfies(
                sent -> assertNotification(sent, "FACILITY", "INFO", "차량 도착 · 소독필증 유효"));
        // 농장이 아닌 축산관계시설에 도착해도 운행 도착지로 연결한다.
        verify(travelPlans).linkEntry(ENTRY, 1L, AT, false);
    }

    @Test
    void notifiesOnlyManagerWhenCertificateExpired() {
        facilityType = LIVESTOCK;
        registeredWithCertificate(AT.minusHours(1));

        service.ingest(event(RecognitionResult.SUCCESS, PLATE));

        assertEntry("EXPIRED", "HOLD", null);
        assertThat(notifications).singleElement().satisfies(
                sent -> assertNotification(sent, "FACILITY", "WARNING", "차량 도착 · 소독필증 만료"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"NO_RECORD", "UNREGISTERED", "USED"})
    void recordsViolationOnArrivalAndNotifiesBothAdministrators(String reason) {
        facilityType = LIVESTOCK;
        if (!"UNREGISTERED".equals(reason)) {
            vehicle = 1L;
        }
        if ("USED".equals(reason)) {
            disinfection = new Disinfection(9L, AT.minusHours(2), AT.plusHours(1), true);
            reason = "NO_RECORD";
        }

        service.ingest(event(RecognitionResult.SUCCESS, PLATE));

        assertEntry(reason, "HOLD", reason);
        assertThat(notifications).extracting(sent -> (Object) sent.get("audience"))
                .containsExactly("FACILITY", "CONTROL");
        assertThat(notifications).extracting(sent -> (Object) sent.get("category"))
                .containsExactly("FACILITY", "VIOLATION");
        assertThat(notifications).extracting(sent -> (Object) sent.get("target"))
                .containsExactly("VISIT", "VIOLATION");
    }

    @Test
    void unreadPlateOnlyWarnsTheFacility() {
        facilityType = LIVESTOCK;
        service.ingest(event(RecognitionResult.FAIL, null));

        assertEntry("RECOGNITION_FAIL", "HOLD", null);
        assertThat(notifications).singleElement().satisfies(sent ->
                assertNotification(sent, "FACILITY", "WARNING", "차량 도착 · 번호판 인식 실패"));
    }

    @Test
    void replayedEventDoesNotAddEntryOrNotification() {
        facilityType = LIVESTOCK;
        replay = 50L;

        service.ingest(event(RecognitionResult.FAIL, null));

        assertThat(savedEntry).isNull();
        assertThat(notifications).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({HUB + ", true, OPEN, 0", HUB + ", false, HOLD, 1", CHECKPOINT + ", true, OPEN, 0",
            CHECKPOINT + ", false, HOLD, 0"})
    void keepsHubAndCheckpointBehaviour(String type, boolean registered, String command, int notified) {
        facilityType = type;
        if (registered) {
            registeredWithCertificate(AT.plusHours(1));
        }

        service.ingest(event(RecognitionResult.SUCCESS, PLATE));

        String reason = HUB.equals(type) ? "NO_RECORD" : "DISINFECT_OK";
        assertEntry(registered ? reason : "UNREGISTERED", command, null);
        assertThat(notifications).hasSize(notified)
                .allSatisfy(sent -> assertNotification(sent, "FACILITY", "WARNING", "미등록 차량 감지"));
    }

    @Test
    void correctionClearsViolationAndReplacesNotificationsWithoutOpeningGate() {
        livestockEntry("UNREGISTERED", "PENDING");
        registeredWithCertificate(AT.plusHours(1));

        service.correctPlate(CONTROL, ENTRY, new PlateCorrection(PLATE));

        assertEntry("DISINFECT_OK", "HOLD", null);
        // 세 컬럼을 나누어 저장하면 ck_entry_violation_detection을 위반한다.
        assertThat(updates).filteredOn(sql -> sql.contains("UPDATE vehicle_entry")).singleElement().asString()
                .contains("violation_type = :violationType", "violation_detected_at = :violationDetectedAt",
                        "review_status = :reviewStatus");
        assertThat(updates).anyMatch(sql -> sql.contains("'HIDDEN'") && sql.contains("'VIOLATION'"));
        assertThat(notifications).singleElement().satisfies(
                sent -> assertNotification(sent, "FACILITY", "INFO", "차량 도착 · 소독필증 유효"));
    }

    @Test
    void correctionWithSameResultKeepsNotifications() {
        livestockEntry("UNREGISTERED", "PENDING");

        service.correctPlate(CONTROL, ENTRY, new PlateCorrection(PLATE));

        assertEntry("UNREGISTERED", "HOLD", "UNREGISTERED");
        assertThat(updates).noneMatch(sql -> sql.contains("'HIDDEN'"));
        assertThat(notifications).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"APPROVED, ENTERED, NONE", "REJECTED, NOT_ENTERED, NONE", ", ENTERED, NONE", ", WAITING, DONE"})
    void rejectsCorrectionAfterDecisionResultOrReview(String decision, String result, String review) {
        livestockEntry("DISINFECT_OK", review);
        state.put("manual_decision", decision);
        state.put("entry_result", result);

        assertConflict(() -> service.correctPlate(CONTROL, ENTRY, new PlateCorrection(PLATE)));
        assertThat(updates).isEmpty();
        assertThat(notifications).isEmpty();
    }

    @Test
    void gateResultCannotReplaceManagerDecisionAtLivestockFacility() {
        livestockEntry("DISINFECT_OK", "NONE");

        assertConflict(() -> service.recordGate(50L, new GateResult(GateCommand.OPEN, EntryResult.ENTERED, NOW)));
        assertThat(updates).isEmpty();
    }

    @Test
    void gateResultIsStillRecordedAtCheckpoint() {
        livestockEntry("NO_RECORD", "NONE");
        facilityType = CHECKPOINT;

        service.recordGate(50L, new GateResult(GateCommand.HOLD, EntryResult.ENTERED, NOW));

        assertThat(updates).singleElement().asString().contains("entry_result = :actual");
        assertThat(notifications).isEmpty();
    }

    private void registeredWithCertificate(OffsetDateTime validUntil) {
        vehicle = 1L;
        disinfection = new Disinfection(9L, AT.minusHours(2), validUntil, false);
    }

    private void livestockEntry(String reason, String reviewStatus) {
        facilityType = LIVESTOCK;
        state.putAll(Map.of("entry_id", ENTRY, "facility_id", FACILITY, "recognition_id", 50L, "plate_no", "88허9999",
                "attempted_at", AT, "judgment_reason", reason, "gate_command", "HOLD", "entry_result", "WAITING",
                "review_status", reviewStatus, "event_recognized_at", AT));
    }

    private void assertEntry(String reason, String command, String violationType) {
        assertThat(savedEntry.get("reason")).isEqualTo(reason);
        assertThat(savedEntry.get("command")).isEqualTo(command);
        assertThat(savedEntry.containsKey("violationType")).isTrue();
        assertThat(savedEntry.containsKey("violationDetectedAt")).isTrue();
        assertThat(savedEntry.get("violationType")).isEqualTo(violationType);
        assertThat(savedEntry.get("violationDetectedAt")).isEqualTo(violationType == null ? null : AT);
        assertThat(savedEntry.get("reviewStatus")).isEqualTo(violationType == null ? "NONE" : "PENDING");
    }

    private static void assertNotification(Map<String, ?> sent, String audience, String severity, String title) {
        assertThat(sent.get("audience")).isEqualTo(audience);
        assertThat(sent.get("severity")).isEqualTo(severity);
        assertThat(sent.get("title")).isEqualTo(title);
    }

    private static void assertConflict(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.STATE_CONFLICT));
    }

    private static PlateEvent event(RecognitionResult result, String plate) {
        BigDecimal confidence = plate == null ? null : new BigDecimal("0.95");
        return new PlateEvent(FACILITY, "mock-camera", AT, result, plate, confidence, confidence, null, "event-1");
    }
}
