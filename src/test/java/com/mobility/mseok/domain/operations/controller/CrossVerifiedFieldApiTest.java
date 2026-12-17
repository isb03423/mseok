package com.mobility.mseok.domain.operations.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItems;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.mobility.mseok.domain.equipment.controller.EquipmentController;
import com.mobility.mseok.domain.equipment.controller.InternalEquipmentController;
import com.mobility.mseok.domain.equipment.dto.EquipmentRequests.Inspection;
import com.mobility.mseok.domain.equipment.dto.EquipmentRequests.Maintenance;
import com.mobility.mseok.domain.equipment.dto.EquipmentRequests.Metric;
import com.mobility.mseok.domain.equipment.dto.EquipmentRequests.OperatingStatus;
import com.mobility.mseok.domain.equipment.dto.EquipmentRequests.PredictionStatus;
import com.mobility.mseok.domain.equipment.dto.EquipmentRequests.Telemetry;
import com.mobility.mseok.domain.equipment.service.EquipmentService;
import com.mobility.mseok.domain.operations.dto.OperationRequests.Completion;
import com.mobility.mseok.domain.operations.dto.OperationRequests.EntryResult;
import com.mobility.mseok.domain.operations.dto.OperationRequests.GateCommand;
import com.mobility.mseok.domain.operations.dto.OperationRequests.GateResult;
import com.mobility.mseok.domain.operations.dto.OperationRequests.PlateEvent;
import com.mobility.mseok.domain.operations.dto.OperationRequests.RecognitionResult;
import com.mobility.mseok.domain.operations.dto.OperationRequests.VisitCreate;
import com.mobility.mseok.domain.operations.dto.OperationRequests.VisitUpdate;
import com.mobility.mseok.domain.operations.service.CertificateService;
import com.mobility.mseok.domain.operations.service.FieldServiceClient;
import com.mobility.mseok.domain.operations.service.FieldServiceClient.CameraRecognition;
import com.mobility.mseok.domain.operations.service.RecognitionQueryService;
import com.mobility.mseok.domain.operations.service.VisitCommandService;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.exception.GlobalExceptionHandler;
import com.mobility.mseok.global.security.FacilityAccess;
import com.mobility.mseok.global.security.FacilityAccess.Scope;
import com.mobility.mseok.global.security.JwtTokenProvider;
import com.mobility.mseok.global.security.SecurityConfig;
import com.mobility.mseok.global.security.SecurityExceptionHandler;
import com.mobility.mseok.global.security.UserRole;

@WebMvcTest(controllers = {
        CameraController.class,
        DriverCertificateController.class,
        HubCertificateController.class,
        InternalVisitController.class,
        RecognitionController.class,
        VisitController.class,
        EquipmentController.class,
        InternalEquipmentController.class
})
@Import({
        SecurityConfig.class,
        JwtTokenProvider.class,
        SecurityExceptionHandler.class,
        GlobalExceptionHandler.class
})
@ActiveProfiles("test")
@TestPropertySource(properties = "app.field.service-key=" + CrossVerifiedFieldApiTest.SERVICE_KEY)
class CrossVerifiedFieldApiTest {

    static final String SERVICE_KEY = "synthetic-cross-service-key";

    private static final String SERVICE_KEY_HEADER = "X-Service-Key";
    private static final String PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON_VALUE;
    private static final String XLSX_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final long HUB_ADMIN_ID = 10L;
    private static final long CONTROL_ADMIN_ID = 20L;
    private static final long DRIVER_ID = 30L;
    private static final long HUB_FACILITY_ID = 100L;
    private static final long OTHER_FACILITY_ID = 999L;
    private static final String SYNTHETIC_PLATE = "99하0000";
    private static final OffsetDateTime SAMPLE_TIME = OffsetDateTime.of(2026, 12, 14, 10, 0, 0, 0,
            ZoneOffset.ofHours(9));

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private FieldServiceClient fieldServiceClient;

    @MockitoBean
    private FacilityAccess facilityAccess;

    @MockitoBean
    private CertificateService certificateService;

    @MockitoBean
    private VisitCommandService visitCommandService;

    @MockitoBean
    private RecognitionQueryService recognitionQueryService;

    @MockitoBean
    private EquipmentService equipmentService;

    @BeforeEach
    void stubDefaultFacilityScope() {
        when(facilityAccess.resolve(any(Jwt.class))).thenAnswer(invocation -> {
            Jwt jwt = invocation.getArgument(0);
            long userId = JwtTokenProvider.extractUserId(jwt);
            String role = jwt.getClaimAsString(JwtTokenProvider.ROLE_CLAIM);
            if (UserRole.CONTROL_ADMIN.name().equals(role)) {
                return new Scope(userId, null);
            }
            if (UserRole.HUB_ADMIN.name().equals(role)) {
                return new Scope(userId, HUB_FACILITY_ID);
            }
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        });
    }

    @ParameterizedTest(name = "{0} {1} {2} 미인증 차단 -> 401")
    @MethodSource("allScopedEndpoints")
    @DisplayName("전체 교차 검증 대상 26개 API 미인증 요청은 401 UNAUTHORIZED를 반환한다")
    void unauthenticatedRequestsAreRejected(String apiId, HttpMethod method, String path) throws Exception {
        mockMvc.perform(request(method, path))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verifyNoServiceInteractions();
    }

    @ParameterizedTest(name = "{0} {1} {2} ({3} -> 403)")
    @MethodSource("wrongRoleMatrix")
    @DisplayName("역할이 맞지 않는 JWT 요청은 403 ACCESS_DENIED를 반환한다")
    void wrongRoleRequestsAreForbidden(String apiId, HttpMethod method, String path, UserRole forbiddenRole,
            String body) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, path)
                .header(HttpHeaders.AUTHORIZATION, bearer(actorId(forbiddenRole), forbiddenRole));
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(body);
        }

        mockMvc.perform(builder)
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        verifyNoServiceInteractions();
    }

    @ParameterizedTest(name = "{0} {2} [{3}] -> {4}")
    @MethodSource("internalDeviceKeyErrorMatrix")
    @DisplayName("내부 현장 연계 API(INT-01/02/07)는 잘못된 장비 키 또는 JWT 단독 요청을 거부한다")
    void internalDeviceKeyErrorsAreRejected(String apiId, HttpMethod method, String path, String mode,
            int expectedStatus, String expectedCode) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, path)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}");
        if ("wrong-key".equals(mode)) {
            builder.header(SERVICE_KEY_HEADER, "wrong-synthetic-key");
        } else if ("blank-key".equals(mode)) {
            builder.header(SERVICE_KEY_HEADER, "   ");
        } else if ("bearer-without-key".equals(mode)) {
            builder.header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN));
        }

        mockMvc.perform(builder)
                .andExpect(status().is(expectedStatus))
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(expectedCode));

        verifyNoServiceInteractions();
    }

    @ParameterizedTest(name = "{0} 타 시설 facilityId 요청 -> 403")
    @MethodSource("facilityScopedQueryEndpoints")
    @DisplayName("HUB_ADMIN이 담당 외 facilityId를 요청하면 403 ACCESS_DENIED를 반환한다")
    void hubAdminCannotQueryOtherFacility(String apiId, String path) throws Exception {
        mockMvc.perform(get(path)
                .param("facilityId", String.valueOf(OTHER_FACILITY_ID))
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        verifyNoServiceInteractions();
    }

    @ParameterizedTest(name = "{0} 입력값 검증 오류 -> 400 INVALID_INPUT")
    @MethodSource("validationErrorMatrix")
    @DisplayName("@Valid 요청 본문 검증 실패 시 400 INVALID_INPUT과 오류 필드 목록을 반환한다")
    void invalidRequestBodiesReturnValidationFieldErrors(String apiId, HttpMethod method, String path,
            boolean internal, String invalidBody, String[] expectedFields) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, path)
                .contentType(MediaType.APPLICATION_JSON)
                .content(invalidBody);
        if (internal) {
            builder.header(SERVICE_KEY_HEADER, SERVICE_KEY);
        } else {
            builder.header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN));
        }

        mockMvc.perform(builder)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.errors[*].field", hasItems(expectedFields)));

        verifyNoServiceInteractions();
    }

    @Test
    @DisplayName("HUB-02: 거점 카메라 목록 조회 시 cameraName과 name 필드를 정규화해 반환한다")
    void hub02CameraStreamsNormalMapsNameFallback() throws Exception {
        when(fieldServiceClient.cameraCatalog(HUB_FACILITY_ID)).thenReturn(List.of(
                Map.of("cameraId", 61, "name", "정문 입구 카메라", "status", "ONLINE",
                        "streamType", "MJPEG", "streamUrl", "https://example.test/cam61.mjpg"),
                Map.of("cameraId", 62, "cameraName", "소독동 카메라", "status", "OFFLINE",
                        "streamType", "MJPEG", "streamUrl", "https://example.test/cam62.mjpg")));

        mockMvc.perform(get("/api/hub/camera-streams")
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.cameras[0].cameraId").value(61))
                .andExpect(jsonPath("$.data.cameras[0].cameraName").value("정문 입구 카메라"))
                .andExpect(jsonPath("$.data.cameras[1].cameraName").value("소독동 카메라"));
    }

    @Test
    @DisplayName("HUB-02: CONTROL_ADMIN이 facilityId를 생략하거나 0 이하로 보내면 400 INVALID_INPUT을 반환한다")
    void hub02CameraStreamsRejectsMissingOrNonPositiveFacilityForControlAdmin() throws Exception {
        mockMvc.perform(get("/api/hub/camera-streams")
                .header(HttpHeaders.AUTHORIZATION, bearer(CONTROL_ADMIN_ID, UserRole.CONTROL_ADMIN)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"));

        mockMvc.perform(get("/api/hub/camera-streams")
                .param("facilityId", "0")
                .header(HttpHeaders.AUTHORIZATION, bearer(CONTROL_ADMIN_ID, UserRole.CONTROL_ADMIN)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"));

        verifyNoInteractions(fieldServiceClient);
    }

    @Test
    @DisplayName("HUB-03: HUB_ADMIN은 시설 소속 카메라 확인 후, CONTROL_ADMIN은 바로 재생 세션을 생성한다")
    void hub03LiveSessionsChecksFacilityCameraForHubAdminAndSkipsForControlAdmin() throws Exception {
        when(fieldServiceClient.cameraCode(HUB_FACILITY_ID, 61L)).thenReturn("CAM-61");
        when(fieldServiceClient.session(61L, HUB_ADMIN_ID))
                .thenReturn(Map.of("sessionId", "hub-session", "playbackUrl", "https://example.test/hub.mjpg"));
        when(fieldServiceClient.session(61L, CONTROL_ADMIN_ID))
                .thenReturn(Map.of("sessionId", "ctl-session", "playbackUrl", "https://example.test/ctl.mjpg"));

        mockMvc.perform(post("/api/hub/cameras/{cameraId}/live-sessions", 61L)
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.sessionId").value("hub-session"));

        verify(fieldServiceClient).cameraCode(HUB_FACILITY_ID, 61L);
        verify(fieldServiceClient).session(61L, HUB_ADMIN_ID);

        mockMvc.perform(post("/api/hub/cameras/{cameraId}/live-sessions", 61L)
                .header(HttpHeaders.AUTHORIZATION, bearer(CONTROL_ADMIN_ID, UserRole.CONTROL_ADMIN)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.sessionId").value("ctl-session"));

        verify(fieldServiceClient).session(61L, CONTROL_ADMIN_ID);
    }

    @Test
    @DisplayName("HUB-03: MJPEG만 허용하고 거점의 카메라 접근 권한을 확인한다")
    void hub03MjpegLiveSessionChecksFacilityCamera() throws Exception {
        mockMvc.perform(post("/api/hub/cameras/{cameraId}/live-sessions", 61L).param("protocol", "WEBRTC")
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"));
        verifyNoInteractions(fieldServiceClient);

        when(fieldServiceClient.cameraCode(HUB_FACILITY_ID, 61L)).thenReturn("CAM-61");
        when(fieldServiceClient.session(61L, HUB_ADMIN_ID))
                .thenReturn(Map.of("playbackUrl", "https://example.test/live.mjpg"));

        mockMvc.perform(post("/api/hub/cameras/{cameraId}/live-sessions", 61L).param("protocol", "MJPEG")
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.playbackUrl").value("https://example.test/live.mjpg"));

        verify(fieldServiceClient).cameraCode(HUB_FACILITY_ID, 61L);
        verify(fieldServiceClient).session(61L, HUB_ADMIN_ID);
    }

    @Test
    @DisplayName("카메라 수동 인식은 시설 권한을 확인하고 저장된 번호판을 응답한다")
    void manualRecognitionChecksFacilityAndReturnsStoredEvent() throws Exception {
        BigDecimal confidence = new BigDecimal("0.91");
        PlateEvent event = new PlateEvent(HUB_FACILITY_ID, "CAM-61", SAMPLE_TIME, RecognitionResult.SUCCESS,
                SYNTHETIC_PLATE, confidence, null, "manual-test");
        when(fieldServiceClient.cameraCode(HUB_FACILITY_ID, 61L)).thenReturn("CAM-61");
        when(fieldServiceClient.recognizeCamera(61L))
                .thenReturn(new CameraRecognition("SUCCESS", SYNTHETIC_PLATE, confidence, SAMPLE_TIME, "manual-test"));
        when(visitCommandService.ingest(event)).thenReturn(Map.of("eventId", 17L));
        when(recognitionQueryService.event(HUB_FACILITY_ID, 17L))
                .thenReturn(Map.of("eventId", 17L, "plateNumber", SYNTHETIC_PLATE, "recognitionStatus", "SUCCESS"));
        String path = "/api/hub/cameras/61/plate-recognitions";
        String token = bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN);

        mockMvc.perform(post(path).param("facilityId", "88888").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isForbidden());
        verifyNoInteractions(fieldServiceClient, visitCommandService);

        mockMvc.perform(post(path).header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eventId").value(17L))
                .andExpect(jsonPath("$.data.plateNumber").value(SYNTHETIC_PLATE));
        verify(visitCommandService).ingest(event);
    }

    @Test
    @DisplayName("영상 프레임이 없으면 수동 인식 시도에 대한 방문 기록을 만들지 않는다")
    void manualRecognitionWithoutFrameDoesNotIngestEvent() throws Exception {
        when(fieldServiceClient.cameraCode(HUB_FACILITY_ID, 61L)).thenReturn("CAM-61");
        when(fieldServiceClient.recognizeCamera(61L))
                .thenReturn(new CameraRecognition("NO_FRAME", null, null, null, null));

        mockMvc.perform(post("/api/hub/cameras/61/plate-recognitions")
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recognitionStatus").value("NO_FRAME"));
        verifyNoInteractions(visitCommandService);
    }

    @Test
    @DisplayName("HUB-04: 숫자 cameraId는 카메라 코드로 변환하고, 문자열 코드는 그대로 조회하며 시설 없는 숫자 ID는 차단한다")
    void hub04PlateEventsResolvesNumericCameraAndPassesCodeDirectly() throws Exception {
        when(fieldServiceClient.cameraCode(HUB_FACILITY_ID, 61L)).thenReturn("CAM-61");
        when(recognitionQueryService.events(HUB_FACILITY_ID, "CAM-61", SAMPLE_TIME, 15L))
                .thenReturn(Map.of("events", List.of(Map.of("eventId", 16L, "plateNumber", SYNTHETIC_PLATE))));
        when(recognitionQueryService.events(HUB_FACILITY_ID, "CAM-DIRECT", null, null))
                .thenReturn(Map.of("events", List.of()));

        mockMvc.perform(get("/api/hub/plate-events")
                .param("cameraId", "61")
                .param("since", SAMPLE_TIME.toString())
                .param("afterEventId", "15")
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.events[0].eventId").value(16));

        mockMvc.perform(get("/api/hub/plate-events")
                .param("cameraId", "CAM-DIRECT")
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.events").isArray());

        mockMvc.perform(get("/api/hub/plate-events")
                .param("cameraId", "61")
                .header(HttpHeaders.AUTHORIZATION, bearer(CONTROL_ADMIN_ID, UserRole.CONTROL_ADMIN)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"));

        verify(fieldServiceClient).cameraCode(HUB_FACILITY_ID, 61L);
        verify(fieldServiceClient, never()).cameraCode(eq(OTHER_FACILITY_ID), eq(61L));
    }

    @Test
    @DisplayName("HUB-05/06: 번호판 인식 이력 목록 및 상세 조회가 담당 시설 범위로 위임된다")
    void hub05And06PlateRecognitionsListAndDetail() throws Exception {
        LocalDate from = LocalDate.of(2026, 12, 1);
        LocalDate to = LocalDate.of(2026, 12, 14);
        when(recognitionQueryService.list(HUB_FACILITY_ID, from, to, "COMPLETED", 1, 10))
                .thenReturn(Map.of("items", List.of(Map.of("recognitionId", 301L)), "pageInfo", Map.of("page", 1)));
        when(recognitionQueryService.detail(HUB_FACILITY_ID, 301L))
                .thenReturn(Map.of("recognitionId", 301L, "recognizedPlate", SYNTHETIC_PLATE));

        mockMvc.perform(get("/api/hub/plate-recognitions")
                .param("fromDate", "2026-12-01")
                .param("toDate", "2026-12-14")
                .param("status", "COMPLETED")
                .param("page", "1")
                .param("size", "10")
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.items[0].recognitionId").value(301));

        mockMvc.perform(get("/api/hub/plate-recognitions/{recognitionId}", 301L)
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recognizedPlate").value(SYNTHETIC_PLATE));
    }

    @Test
    @DisplayName("HUB-07~10: 차량 방문 등록, 수정, 진입 판단, 소독 완료 API가 정상 상태 코드와 본문을 반환한다")
    void hub07To10VisitLifecycleEndpoints() throws Exception {
        Scope hubScope = new Scope(HUB_ADMIN_ID, HUB_FACILITY_ID);
        when(visitCommandService.create(eq(hubScope), any(VisitCreate.class)))
                .thenReturn(Map.of("visitId", 401L, "plateNumber", SYNTHETIC_PLATE, "registered", true));
        when(visitCommandService.update(eq(hubScope), eq(401L), any(VisitUpdate.class)))
                .thenReturn(Map.of("visitId", 401L, "draftCertificate", Map.of("routeFrom", "시험 출발지")));
        when(visitCommandService.decision(hubScope, 401L))
                .thenReturn(Map.of("judgment", "UNFULFILLED", "judgmentReason", "NO_RECORD", "gateCommand", "HOLD"));
        when(certificateService.complete(eq(hubScope), eq(401L), any(Completion.class)))
                .thenReturn(Map.of("certificateId", 501L, "certificateNo", "CERT-TEST-001"));

        mockMvc.perform(post("/api/hub/visits")
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"facilityId":100,"plateNumber":"99하0000"}
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.visitId").value(401));

        mockMvc.perform(patch("/api/hub/visits/{visitId}", 401L)
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"routeFrom":"시험 출발지"}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.draftCertificate.routeFrom").value("시험 출발지"));

        mockMvc.perform(post("/api/hub/visits/{visitId}/entry-decisions", 401L)
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.gateCommand").value("HOLD"));

        mockMvc.perform(post("/api/hub/visits/{visitId}/disinfection-completion", 401L)
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"completedAt":"2026-12-14T10:00:00+09:00","idempotencyKey":"cross-key-01"}
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.certificateId").value(501));
    }

    @Test
    @DisplayName("HUB-12~14: 거점 소독필증 목록, 상세, 재출력(본문 유무 모두) 요청을 정상 처리한다")
    void hub12To14CertificatesListDetailAndReprint() throws Exception {
        Scope hubScope = new Scope(HUB_ADMIN_ID, HUB_FACILITY_ID);
        when(certificateService.hubList(HUB_FACILITY_ID, null, null, "Y", SYNTHETIC_PLATE, 0, 20))
                .thenReturn(Map.of("items", List.of(Map.of("certificateId", 501L))));
        when(certificateService.hubDetail(HUB_FACILITY_ID, 501L))
                .thenReturn(Map.of("certificateId", 501L, "status", "VALID"));
        when(certificateService.reprint(hubScope, 501L, "용지 걸림 재출력"))
                .thenReturn(Map.of("certificateId", 501L, "reprintCount", 1L));
        when(certificateService.reprint(hubScope, 501L, null))
                .thenReturn(Map.of("certificateId", 501L, "reprintCount", 2L));

        mockMvc.perform(get("/api/hub/disinfection-certificates")
                .param("completed", "Y")
                .param("plateNumber", SYNTHETIC_PLATE)
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].certificateId").value(501));

        mockMvc.perform(get("/api/hub/disinfection-certificates/{certificateId}", 501L)
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("VALID"));

        mockMvc.perform(post("/api/hub/disinfection-certificates/{certificateId}/reprint", 501L)
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"reason":"용지 걸림 재출력"}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reprintCount").value(1));

        mockMvc.perform(post("/api/hub/disinfection-certificates/{certificateId}/reprint", 501L)
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reprintCount").value(2));
    }

    @Test
    @DisplayName("HUB-15: 거점 소독필증 엑셀 다운로드가 XLSX 헤더와 워크시트 XML을 반환한다")
    void hub15CertificateExportStreamsXlsxWorkbook() throws Exception {
        when(certificateService.export(HUB_FACILITY_ID, null, null, "ALL", null)).thenReturn(List.of(Map.of(
                "visitId", 401L,
                "plateNumber", SYNTHETIC_PLATE,
                "vehicleType", "VT01",
                "issuedAt", SAMPLE_TIME.toString(),
                "certificateNo", "CERT&TEST<1>",
                "status", "VALID")));

        byte[] content = mockMvc.perform(get("/api/hub/disinfection-certificates/export")
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(XLSX_TYPE))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"disinfection-certificates.xlsx\""))
                .andReturn()
                .getResponse()
                .getContentAsByteArray();

        String sheetXml = readSheetXml(content);
        assertThat(sheetXml).contains(SYNTHETIC_PLATE).contains("CERT&amp;TEST&lt;1&gt;");
    }

    @Test
    @DisplayName("DRV-03~05: 운전자 소독필증 목록, 최근 필증, 상세 조회 및 필수 vehicleId 누락 검증")
    void drv03To05DriverCertificatesNormalAndMissingVehicleId() throws Exception {
        LocalDate from = LocalDate.of(2026, 12, 1);
        LocalDate to = LocalDate.of(2026, 12, 14);
        when(certificateService.driverList(DRIVER_ID, 601L, from, to, 0, 20))
                .thenReturn(Map.of("items", List.of(Map.of("certificateId", 501L))));
        when(certificateService.driverDetail(DRIVER_ID, 601L, true))
                .thenReturn(Map.of("certificateId", 501L, "status", "VALID"));
        when(certificateService.driverDetail(DRIVER_ID, 501L, false))
                .thenReturn(Map.of("certificateId", 501L, "plateNumber", SYNTHETIC_PLATE));

        mockMvc.perform(get("/api/me/disinfection-certificates")
                .param("vehicleId", "601")
                .param("fromDate", "2026-12-01")
                .param("toDate", "2026-12-14")
                .header(HttpHeaders.AUTHORIZATION, bearer(DRIVER_ID, UserRole.DRIVER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.items[0].certificateId").value(501));

        mockMvc.perform(get("/api/me/disinfection-certificates/latest")
                .param("vehicleId", "601")
                .header(HttpHeaders.AUTHORIZATION, bearer(DRIVER_ID, UserRole.DRIVER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("VALID"));

        mockMvc.perform(get("/api/me/disinfection-certificates/latest")
                .header(HttpHeaders.AUTHORIZATION, bearer(DRIVER_ID, UserRole.DRIVER)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));

        mockMvc.perform(get("/api/me/disinfection-certificates/{certificateId}", 501L)
                .header(HttpHeaders.AUTHORIZATION, bearer(DRIVER_ID, UserRole.DRIVER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.plateNumber").value(SYNTHETIC_PLATE));
    }

    @Test
    @DisplayName("EQP-01~04: 설비 모니터링, 계측 이력(및 파라미터 오류), 고장 예측 현황·상세를 검증한다")
    void eqp01To04MonitoringTelemetryAndPredictiveQueries() throws Exception {
        OffsetDateTime from = SAMPLE_TIME.minusHours(1);
        OffsetDateTime to = SAMPLE_TIME;
        LocalDate fromDate = LocalDate.of(2026, 12, 1);
        LocalDate toDate = LocalDate.of(2026, 12, 14);
        when(equipmentService.monitoring(HUB_FACILITY_ID))
                .thenReturn(Map.of("kpi", Map.of("totalCount", 1)));
        when(equipmentService.telemetry(HUB_FACILITY_ID, 701L, Metric.PRESSURE, from, to, "5m"))
                .thenReturn(Map.of("series", List.of(Map.of("value", 1.25))));
        when(equipmentService.predictive(HUB_FACILITY_ID, PredictionStatus.WARNING))
                .thenReturn(Map.of("kpi", Map.of("warningCount", 1)));
        when(equipmentService.prediction(HUB_FACILITY_ID, 701L, fromDate, toDate))
                .thenReturn(Map.of("remainingLifeDays", 5));

        mockMvc.perform(get("/api/hub/equipments/monitoring")
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpi.totalCount").value(1));

        mockMvc.perform(get("/api/hub/equipments/{equipmentId}/telemetry", 701L)
                .param("metric", "PRESSURE")
                .param("from", from.toString())
                .param("to", to.toString())
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.series[0].value").value(1.25));

        mockMvc.perform(get("/api/hub/equipments/{equipmentId}/telemetry", 701L)
                .param("metric", "INVALID_METRIC")
                .param("from", from.toString())
                .param("to", to.toString())
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));

        mockMvc.perform(get("/api/hub/equipments/predictive-maintenance")
                .param("status", "WARNING")
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpi.warningCount").value(1));

        mockMvc.perform(get("/api/hub/equipments/{equipmentId}/predictive-maintenance", 701L)
                .param("fromDate", "2026-12-01")
                .param("toDate", "2026-12-14")
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.remainingLifeDays").value(5));
    }

    @Test
    @DisplayName("EQP-05~07: 설비 점검 계획 등록, 정비 이력 조회 및 등록이 정상 상태 코드를 반환한다")
    void eqp05To07InspectionPlansAndMaintenanceEndpoints() throws Exception {
        Scope hubScope = new Scope(HUB_ADMIN_ID, HUB_FACILITY_ID);
        LocalDate futureDate = LocalDate.now().plusDays(1);
        LocalDate pastDate = LocalDate.now().minusDays(1);
        when(equipmentService.inspection(eq(hubScope), eq(701L), any(Inspection.class)))
                .thenReturn(Map.of("planId", 801L, "status", "SCHEDULED"));
        when(equipmentService.maintenanceList(HUB_FACILITY_ID, 701L, 0, 20))
                .thenReturn(Map.of("items", List.of(Map.of("maintenanceId", 901L))));
        when(equipmentService.maintenance(eq(hubScope), eq(701L), any(Maintenance.class)))
                .thenReturn(Map.of("maintenanceId", 902L, "result", "COMPLETED"));

        mockMvc.perform(post("/api/hub/equipments/{equipmentId}/inspection-plans", 701L)
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"scheduledDate":"%s","assigneeName":"점검 담당자","note":"노즐 점검"}
                        """.formatted(futureDate)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.planId").value(801));

        mockMvc.perform(get("/api/hub/equipments/{equipmentId}/maintenances", 701L)
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].maintenanceId").value(901));

        mockMvc.perform(post("/api/hub/equipments/{equipmentId}/maintenances", 701L)
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"performedDate":"%s","workDescription":"펌프 필터 교체","result":"COMPLETED"}
                        """.formatted(pastDate)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.maintenanceId").value(902));
    }

    @Test
    @DisplayName("INT-01/02/07: 유효한 X-Service-Key 요청은 각각 201, 200, 202로 정상 처리된다")
    void int01Int02Int07InternalEndpointsAcceptValidServiceKey() throws Exception {
        when(visitCommandService.ingest(any(PlateEvent.class)))
                .thenReturn(Map.of("eventId", 1001L, "gateCommand", "OPEN"));
        when(visitCommandService.recordGate(eq(1001L), any(GateResult.class)))
                .thenReturn(Map.of("entryId", 2001L, "mismatchDetected", false));
        when(equipmentService.ingest(eq(701L), any(Telemetry.class)))
                .thenReturn(Map.of("receivedAt", SAMPLE_TIME.toString(), "alertTriggered", false));

        mockMvc.perform(post("/internal/plate-events")
                .header(SERVICE_KEY_HEADER, SERVICE_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"facilityId":100,"cameraCode":"CAM-01","detectedAt":"2026-12-14T10:00:00+09:00",
                         "recognitionResult":"SUCCESS","plateNumber":"99하0000","confidence":0.95,
                         "eventKey":"evt-cross-01"}
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.eventId").value(1001));

        mockMvc.perform(post("/internal/plate-events/{eventId}/gate-results", 1001L)
                .header(SERVICE_KEY_HEADER, SERVICE_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"gateCommand":"OPEN","entryResult":"ENTERED","occurredAt":"2026-12-14T10:00:05+09:00"}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mismatchDetected").value(false));

        mockMvc.perform(post("/internal/equipments/{equipmentId}/telemetry", 701L)
                .header(SERVICE_KEY_HEADER, SERVICE_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"measuredAt":"2026-12-14T10:00:00+09:00","temperatureC":-2.5,"pressureMpa":1.2,
                         "chemicalRemainPct":85.5,"flowRateLpm":3.4,"operatingStatus":"NORMAL"}
                        """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.alertTriggered").value(false));

        verify(visitCommandService).ingest(new PlateEvent(100L, "CAM-01", SAMPLE_TIME, RecognitionResult.SUCCESS,
                SYNTHETIC_PLATE, new BigDecimal("0.95"), null, "evt-cross-01"));
        verify(visitCommandService).recordGate(1001L, new GateResult(GateCommand.OPEN, EntryResult.ENTERED,
                SAMPLE_TIME.plusSeconds(5)));
        verify(equipmentService).ingest(701L, new Telemetry(SAMPLE_TIME, new BigDecimal("-2.5"),
                new BigDecimal("1.2"), new BigDecimal("85.5"), new BigDecimal("3.4"), OperatingStatus.NORMAL));
    }

    @Test
    @DisplayName("Refresh 토큰은 API 호출에서 401 INVALID_TOKEN으로, 비활성 계정 범위는 403 ACCESS_DENIED로 거부된다")
    void refreshTokenAndDeniedFacilityScopeAreRejected() throws Exception {
        String refreshBearer = "Bearer " + jwtTokenProvider.issueRefreshToken(HUB_ADMIN_ID);

        mockMvc.perform(get("/api/hub/plate-recognitions")
                .header(HttpHeaders.AUTHORIZATION, refreshBearer))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));

        mockMvc.perform(get("/api/me/disinfection-certificates")
                .header(HttpHeaders.AUTHORIZATION, refreshBearer))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));

        when(facilityAccess.resolve(any(Jwt.class))).thenThrow(new BusinessException(ErrorCode.ACCESS_DENIED));

        mockMvc.perform(get("/api/hub/plate-recognitions/{recognitionId}", 301L)
                .header(HttpHeaders.AUTHORIZATION, bearer(HUB_ADMIN_ID, UserRole.HUB_ADMIN)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        verifyNoServiceInteractions();
    }

    private static Stream<Arguments> allScopedEndpoints() {
        return Stream.of(
                Arguments.of("HUB-02", HttpMethod.GET, "/api/hub/camera-streams"),
                Arguments.of("HUB-03", HttpMethod.POST, "/api/hub/cameras/61/live-sessions"),
                Arguments.of("HUB-04", HttpMethod.GET, "/api/hub/plate-events"),
                Arguments.of("HUB-05", HttpMethod.GET, "/api/hub/plate-recognitions"),
                Arguments.of("HUB-06", HttpMethod.GET, "/api/hub/plate-recognitions/301"),
                Arguments.of("HUB-07", HttpMethod.POST, "/api/hub/visits"),
                Arguments.of("HUB-08", HttpMethod.PATCH, "/api/hub/visits/401"),
                Arguments.of("HUB-09", HttpMethod.POST, "/api/hub/visits/401/entry-decisions"),
                Arguments.of("HUB-10", HttpMethod.POST, "/api/hub/visits/401/disinfection-completion"),
                Arguments.of("HUB-12", HttpMethod.GET, "/api/hub/disinfection-certificates"),
                Arguments.of("HUB-13", HttpMethod.GET, "/api/hub/disinfection-certificates/501"),
                Arguments.of("HUB-14", HttpMethod.POST, "/api/hub/disinfection-certificates/501/reprint"),
                Arguments.of("HUB-15", HttpMethod.GET, "/api/hub/disinfection-certificates/export"),
                Arguments.of("DRV-03", HttpMethod.GET, "/api/me/disinfection-certificates"),
                Arguments.of("DRV-04", HttpMethod.GET, "/api/me/disinfection-certificates/latest"),
                Arguments.of("DRV-05", HttpMethod.GET, "/api/me/disinfection-certificates/501"),
                Arguments.of("EQP-01", HttpMethod.GET, "/api/hub/equipments/monitoring"),
                Arguments.of("EQP-02", HttpMethod.GET, "/api/hub/equipments/701/telemetry"),
                Arguments.of("EQP-03", HttpMethod.GET, "/api/hub/equipments/predictive-maintenance"),
                Arguments.of("EQP-04", HttpMethod.GET, "/api/hub/equipments/701/predictive-maintenance"),
                Arguments.of("EQP-05", HttpMethod.POST, "/api/hub/equipments/701/inspection-plans"),
                Arguments.of("EQP-06", HttpMethod.GET, "/api/hub/equipments/701/maintenances"),
                Arguments.of("EQP-07", HttpMethod.POST, "/api/hub/equipments/701/maintenances"),
                Arguments.of("INT-01", HttpMethod.POST, "/internal/plate-events"),
                Arguments.of("INT-02", HttpMethod.POST, "/internal/plate-events/1001/gate-results"),
                Arguments.of("INT-07", HttpMethod.POST, "/internal/equipments/701/telemetry"));
    }

    private static Stream<Arguments> wrongRoleMatrix() {
        LocalDate futureDate = LocalDate.now().plusDays(1);
        LocalDate pastDate = LocalDate.now().minusDays(1);
        String visitBody = "{\"facilityId\":100,\"plateNumber\":\"99하0000\"}";
        String updateBody = "{\"routeFrom\":\"시험 출발지\"}";
        String completionBody = "{\"completedAt\":\"2026-12-14T10:00:00+09:00\"}";
        String inspectionBody = "{\"scheduledDate\":\"" + futureDate + "\",\"assigneeName\":\"점검 담당자\"}";
        String maintenanceBody = "{\"performedDate\":\"" + pastDate
                + "\",\"workDescription\":\"필터 교체\",\"result\":\"COMPLETED\"}";
        String telemetryPath = "/api/hub/equipments/701/telemetry"
                + "?metric=PRESSURE&from=2026-12-14T00:00:00Z&to=2026-12-14T01:00:00Z";
        String latestPath = "/api/me/disinfection-certificates/latest?vehicleId=601";
        return Stream.of(
                Arguments.of("HUB-02", HttpMethod.GET, "/api/hub/camera-streams", UserRole.DRIVER, null),
                Arguments.of("HUB-03", HttpMethod.POST, "/api/hub/cameras/61/live-sessions", UserRole.DRIVER, null),
                Arguments.of("HUB-04", HttpMethod.GET, "/api/hub/plate-events", UserRole.DRIVER, null),
                Arguments.of("HUB-05", HttpMethod.GET, "/api/hub/plate-recognitions", UserRole.DRIVER, null),
                Arguments.of("HUB-06", HttpMethod.GET, "/api/hub/plate-recognitions/301", UserRole.DRIVER, null),
                Arguments.of("HUB-07", HttpMethod.POST, "/api/hub/visits", UserRole.DRIVER, visitBody),
                Arguments.of("HUB-08", HttpMethod.PATCH, "/api/hub/visits/401", UserRole.DRIVER, updateBody),
                Arguments.of("HUB-09", HttpMethod.POST, "/api/hub/visits/401/entry-decisions", UserRole.DRIVER, null),
                Arguments.of("HUB-10", HttpMethod.POST, "/api/hub/visits/401/disinfection-completion",
                        UserRole.DRIVER, completionBody),
                Arguments.of("HUB-12", HttpMethod.GET, "/api/hub/disinfection-certificates", UserRole.DRIVER, null),
                Arguments.of("HUB-13", HttpMethod.GET, "/api/hub/disinfection-certificates/501", UserRole.DRIVER, null),
                Arguments.of("HUB-14", HttpMethod.POST, "/api/hub/disinfection-certificates/501/reprint",
                        UserRole.DRIVER, null),
                Arguments.of("HUB-15", HttpMethod.GET, "/api/hub/disinfection-certificates/export", UserRole.DRIVER,
                        null),
                Arguments.of("EQP-01", HttpMethod.GET, "/api/hub/equipments/monitoring", UserRole.DRIVER, null),
                Arguments.of("EQP-02", HttpMethod.GET, telemetryPath, UserRole.DRIVER, null),
                Arguments.of("EQP-03", HttpMethod.GET, "/api/hub/equipments/predictive-maintenance", UserRole.DRIVER,
                        null),
                Arguments.of("EQP-04", HttpMethod.GET, "/api/hub/equipments/701/predictive-maintenance",
                        UserRole.DRIVER, null),
                Arguments.of("EQP-05", HttpMethod.POST, "/api/hub/equipments/701/inspection-plans", UserRole.DRIVER,
                        inspectionBody),
                Arguments.of("EQP-06", HttpMethod.GET, "/api/hub/equipments/701/maintenances", UserRole.DRIVER, null),
                Arguments.of("EQP-07", HttpMethod.POST, "/api/hub/equipments/701/maintenances", UserRole.DRIVER,
                        maintenanceBody),
                Arguments.of("DRV-03", HttpMethod.GET, "/api/me/disinfection-certificates", UserRole.HUB_ADMIN, null),
                Arguments.of("DRV-04", HttpMethod.GET, latestPath, UserRole.HUB_ADMIN, null),
                Arguments.of("DRV-05", HttpMethod.GET, "/api/me/disinfection-certificates/501", UserRole.HUB_ADMIN,
                        null),
                Arguments.of("DRV-03", HttpMethod.GET, "/api/me/disinfection-certificates", UserRole.CONTROL_ADMIN,
                        null),
                Arguments.of("DRV-04", HttpMethod.GET, latestPath, UserRole.CONTROL_ADMIN, null),
                Arguments.of("DRV-05", HttpMethod.GET, "/api/me/disinfection-certificates/501",
                        UserRole.CONTROL_ADMIN, null));
    }

    private static Stream<Arguments> internalDeviceKeyErrorMatrix() {
        List<String[]> endpoints = List.of(
                new String[]{"INT-01", "/internal/plate-events"},
                new String[]{"INT-02", "/internal/plate-events/1001/gate-results"},
                new String[]{"INT-07", "/internal/equipments/701/telemetry"});
        return endpoints.stream().flatMap(endpoint -> Stream.of(
                Arguments.of(endpoint[0], HttpMethod.POST, endpoint[1], "wrong-key", 401, "UNAUTHORIZED"),
                Arguments.of(endpoint[0], HttpMethod.POST, endpoint[1], "blank-key", 401, "UNAUTHORIZED"),
                Arguments.of(endpoint[0], HttpMethod.POST, endpoint[1], "bearer-without-key", 403, "ACCESS_DENIED")));
    }

    private static Stream<Arguments> facilityScopedQueryEndpoints() {
        return Stream.of(
                Arguments.of("HUB-02", "/api/hub/camera-streams"),
                Arguments.of("HUB-04", "/api/hub/plate-events"),
                Arguments.of("HUB-12", "/api/hub/disinfection-certificates"),
                Arguments.of("HUB-15", "/api/hub/disinfection-certificates/export"),
                Arguments.of("EQP-01", "/api/hub/equipments/monitoring"),
                Arguments.of("EQP-03", "/api/hub/equipments/predictive-maintenance"));
    }

    private static Stream<Arguments> validationErrorMatrix() {
        String over20 = "1".repeat(21);
        String over255 = "가".repeat(256);
        LocalDate pastDate = LocalDate.now().minusDays(2);
        LocalDate futureDate = LocalDate.now().plusDays(2);
        return Stream.of(
                Arguments.of("HUB-07", HttpMethod.POST, "/api/hub/visits", false,
                        "{\"facilityId\":0,\"plateNumber\":\" \"}",
                        new String[]{"facilityId", "plateNumber"}),
                Arguments.of("HUB-08", HttpMethod.PATCH, "/api/hub/visits/401", false,
                        "{\"plateNumber\":\"" + over20 + "\"}",
                        new String[]{"plateNumber"}),
                Arguments.of("HUB-10", HttpMethod.POST, "/api/hub/visits/401/disinfection-completion", false,
                        "{\"disinfectionNote\":\"완료 시각 누락\"}",
                        new String[]{"completedAt"}),
                Arguments.of("HUB-14", HttpMethod.POST, "/api/hub/disinfection-certificates/501/reprint", false,
                        "{\"reason\":\"" + over255 + "\"}",
                        new String[]{"reason"}),
                Arguments.of("EQP-05", HttpMethod.POST, "/api/hub/equipments/701/inspection-plans", false,
                        "{\"scheduledDate\":\"" + pastDate + "\",\"assigneeName\":\"\"}",
                        new String[]{"scheduledDate", "assigneeName"}),
                Arguments.of("EQP-07", HttpMethod.POST, "/api/hub/equipments/701/maintenances", false,
                        "{\"performedDate\":\"" + futureDate + "\",\"workDescription\":\"\",\"result\":\"\"}",
                        new String[]{"performedDate", "workDescription", "result"}),
                Arguments.of("INT-01", HttpMethod.POST, "/internal/plate-events", true,
                        "{\"facilityId\":0,\"cameraCode\":\"\",\"confidence\":1.5,\"eventKey\":\"\"}",
                        new String[]{"facilityId", "cameraCode", "detectedAt", "recognitionResult", "confidence",
                                "eventKey"}),
                Arguments.of("INT-02", HttpMethod.POST, "/internal/plate-events/1001/gate-results", true,
                        "{}",
                        new String[]{"gateCommand", "entryResult", "occurredAt"}),
                Arguments.of("INT-07", HttpMethod.POST, "/internal/equipments/701/telemetry", true,
                        "{\"measuredAt\":\"2026-12-14T10:00:00+09:00\",\"temperatureC\":10.0,"
                                + "\"pressureMpa\":-0.1,\"chemicalRemainPct\":100.01,\"flowRateLpm\":-1}",
                        new String[]{"pressureMpa", "chemicalRemainPct", "flowRateLpm", "operatingStatus"}));
    }

    private String bearer(long userId, UserRole role) {
        return "Bearer " + jwtTokenProvider.issueAccessToken(userId, role);
    }

    private long actorId(UserRole role) {
        return switch (role) {
            case HUB_ADMIN -> HUB_ADMIN_ID;
            case CONTROL_ADMIN -> CONTROL_ADMIN_ID;
            case DRIVER -> DRIVER_ID;
        };
    }

    private void verifyNoServiceInteractions() {
        verifyNoInteractions(fieldServiceClient, certificateService, visitCommandService, recognitionQueryService,
                equipmentService);
    }

    private static String readSheetXml(byte[] xlsxBytes) throws Exception {
        try (ZipInputStream stream = new ZipInputStream(new ByteArrayInputStream(xlsxBytes))) {
            ZipEntry entry;
            while ((entry = stream.getNextEntry()) != null) {
                if ("xl/worksheets/sheet1.xml".equals(entry.getName())) {
                    return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                }
                stream.closeEntry();
            }
        }
        throw new AssertionError("xl/worksheets/sheet1.xml 항목이 없습니다.");
    }
}
