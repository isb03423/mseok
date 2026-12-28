package com.mobility.mseok.domain.control.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.mobility.mseok.domain.auth.controller.LivestockManagerController;
import com.mobility.mseok.domain.auth.entity.UserAccount;
import com.mobility.mseok.domain.auth.repository.UserAccountRepository;
import com.mobility.mseok.domain.auth.service.LivestockManagerService;
import com.mobility.mseok.domain.control.dto.AdminDashboardResponse;
import com.mobility.mseok.domain.control.repository.NotificationRepository;
import com.mobility.mseok.domain.control.repository.NotificationRepository.NotificationTarget;
import com.mobility.mseok.domain.control.repository.ViolationRepository;
import com.mobility.mseok.domain.control.repository.ViolationRepository.LockedViolation;
import com.mobility.mseok.domain.control.repository.VisitRepository;
import com.mobility.mseok.domain.control.service.AdminAnalyticsService;
import com.mobility.mseok.domain.control.service.AdminCertificateService;
import com.mobility.mseok.domain.control.service.AdminFacilityService;
import com.mobility.mseok.domain.control.service.AdminGpsService;
import com.mobility.mseok.domain.control.service.AdminVehicleService;
import com.mobility.mseok.domain.control.service.HubDashboardService;
import com.mobility.mseok.domain.control.service.NotificationService;
import com.mobility.mseok.domain.control.service.NotificationSseService;
import com.mobility.mseok.domain.control.service.ViolationService;
import com.mobility.mseok.domain.control.service.VisitService;
import com.mobility.mseok.domain.control.support.ControlClock;
import com.mobility.mseok.domain.control.support.ControlSupport.TimeRange;
import com.mobility.mseok.domain.control.support.NotificationAudience;
import com.mobility.mseok.domain.facility.entity.Facility;
import com.mobility.mseok.domain.facility.enums.FacilityType;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.exception.GlobalExceptionHandler;
import com.mobility.mseok.global.security.FacilityAccess;
import com.mobility.mseok.global.security.JwtTokenProvider;
import com.mobility.mseok.global.security.SecurityConfig;
import com.mobility.mseok.global.security.SecurityExceptionHandler;
import com.mobility.mseok.global.security.UserRole;

@WebMvcTest(controllers = {AdminAnalyticsController.class, AdminCertificateController.class,
        AdminFacilityController.class, AdminGpsController.class, AdminVehicleController.class,
        AdminVisitController.class, HubControlController.class, NotificationController.class,
        ViolationController.class, LivestockManagerController.class})
@Import({SecurityConfig.class, JwtTokenProvider.class, SecurityExceptionHandler.class, GlobalExceptionHandler.class,
        FacilityAccess.class, ControlClock.class, ViolationService.class, NotificationService.class,
        VisitService.class})
@ActiveProfiles("test")
class CrossVerifiedControlApiTest {

    private static final long USER_ID = 20L;
    private static final long FACILITY_ID = 3L;
    private static final String ACTION = """
            {"reviewStatus":"DONE","reviewResult":"VIOLATION","actionType":"RESTRICT_ENTRY","note":"  테스트 조치  "}
            """;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JwtTokenProvider tokens;

    @MockitoBean
    private UserAccountRepository accounts;

    @MockitoBean
    private LivestockManagerService livestockManagers;

    @MockitoBean
    private AdminAnalyticsService analytics;

    @MockitoBean
    private AdminCertificateService certificates;

    @MockitoBean
    private AdminFacilityService facilities;

    @MockitoBean
    private AdminGpsService gps;

    @MockitoBean
    private AdminVehicleService vehicles;

    @MockitoBean
    private HubDashboardService hubDashboard;

    @MockitoBean
    private VisitRepository visits;

    @MockitoBean
    private NotificationRepository notifications;

    @MockitoBean
    private NotificationSseService notificationSseService;

    @MockitoBean
    private ViolationRepository violations;

    @ParameterizedTest(name = "{0} {1} {2} 미인증·권한 부족 거절")
    @CsvSource(textBlock = """
            ADM-01, GET, /api/admin/dashboard, CONTROL_ADMIN
            ADM-02, GET, /api/admin/vehicles, ADMIN
            ADM-03, GET, /api/admin/vehicles/1, ADMIN
            ADM-04, GET, /api/admin/vehicles/1/visits, ADMIN
            ADM-05, GET, /api/admin/visits, CONTROL_ADMIN
            ADM-08, GET, /api/admin/vehicles/1/gps-tracks, CONTROL_ADMIN
            ADM-09, GET, /api/admin/facilities, CONTROL_ADMIN
            ADM-12, GET, /api/admin/disinfection-certificates/1, CONTROL_ADMIN
            ADM-13, GET, /api/admin/biosecurity-violations/summary, CONTROL_ADMIN
            ADM-14, GET, /api/admin/biosecurity-statistics, CONTROL_ADMIN
            COM-01, GET, /api/biosecurity-violations, ADMIN
            COM-02, GET, /api/biosecurity-violations/1, ADMIN
            COM-03, POST, /api/biosecurity-violations/1/actions, ADMIN
            COM-04, GET, /api/notifications, ADMIN
            COM-04-SSE, GET, /api/notifications/stream, ADMIN
            COM-05, PATCH, /api/notifications/1/read, ADMIN
            COM-05-ALL, PATCH, /api/notifications/read-all, ADMIN
            HUB-01, GET, /api/hub/dashboard, ADMIN
            HUB-11, GET, /api/hub/visits, ADMIN
            HUB-16, GET, /api/hub/biosecurity-violations/summary, ADMIN
            """)
    void enforcesAuthenticationAndRole(String apiId, String method, String path, String audience) throws Exception {
        mvc.perform(route(method, path))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        UserRole disallowed = "CONTROL_ADMIN".equals(audience) ? UserRole.HUB_ADMIN : UserRole.DRIVER;
        mvc.perform(route(method, path).header(HttpHeaders.AUTHORIZATION, bearer(disallowed)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        verifyNoInteractions(accounts);
    }

    @ParameterizedTest(name = "LIVESTOCK_ADMIN {0} {1} 거절")
    @CsvSource(textBlock = """
            GET, /api/hub/dashboard
            GET, /api/admin/dashboard
            GET, /api/admin/livestock-managers
            GET, /api/admin/livestock-managers/facilities
            GET, /api/biosecurity-violations
            """)
    void rejectsLivestockAdministrator(String method, String path) throws Exception {
        mvc.perform(route(method, path).header(HttpHeaders.AUTHORIZATION, bearer(UserRole.LIVESTOCK_ADMIN)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        verifyNoInteractions(accounts, livestockManagers);
    }

    @Test
    @DisplayName("축산관계시설 관리자 등록은 201, 다른 역할의 등록·변경은 403")
    void restrictsLivestockManagerWrites() throws Exception {
        authenticate(UserRole.CONTROL_ADMIN, true);
        String create = """
                {"userName":"테스트 관리자","phone":"01000009201","facilityId":9}
                """;
        mvc.perform(post("/api/admin/livestock-managers").contentType(MediaType.APPLICATION_JSON).content(create)
                .header(HttpHeaders.AUTHORIZATION, bearer(UserRole.CONTROL_ADMIN)))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/admin/livestock-managers").contentType(MediaType.APPLICATION_JSON).content(create)
                .header(HttpHeaders.AUTHORIZATION, bearer(UserRole.HUB_ADMIN)))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/admin/livestock-managers/1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"active\":false}").header(HttpHeaders.AUTHORIZATION, bearer(UserRole.LIVESTOCK_ADMIN)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("ADM-01 통합관제 대시보드의 기본 조회 기간과 지표")
    void bindsDashboardDefaults() throws Exception {
        authenticate(UserRole.CONTROL_ADMIN, true);
        AdminDashboardResponse.Kpi kpi = new AdminDashboardResponse.Kpi(4, 3, 0, 1, 0, 80, 0, 1, 0);
        when(analytics.getAdminDashboard(null, "7D", "ENTRIES"))
                .thenReturn(
                        new AdminDashboardResponse(kpi, null, List.of(), null, List.of(), null, List.of(), List.of(),
                                List.of()));

        mvc.perform(get("/api/admin/dashboard").header(HttpHeaders.AUTHORIZATION, bearer(UserRole.CONTROL_ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.kpi.registeredVehicleCount").value(4));
    }

    @Test
    @DisplayName("ADM-01 비활성 통합관리자 접근 거절")
    void rejectsDeactivatedAdministrator() throws Exception {
        authenticate(UserRole.CONTROL_ADMIN, false);
        mvc.perform(get("/api/admin/dashboard").header(HttpHeaders.AUTHORIZATION, bearer(UserRole.CONTROL_ADMIN)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        verifyNoInteractions(analytics);
    }

    @Test
    @DisplayName("ADM-12 존재하지 않는 필증을 표준 404 응답으로 반환")
    void returnsProblemForMissingCertificate() throws Exception {
        authenticate(UserRole.CONTROL_ADMIN, true);
        when(certificates.getCertificateDetail(9L)).thenThrow(new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));

        mvc.perform(get("/api/admin/disinfection-certificates/9")
                .header(HttpHeaders.AUTHORIZATION, bearer(UserRole.CONTROL_ADMIN)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    @DisplayName("HUB-11 타 시설 요청을 저장소 조회 전에 거절")
    void rejectsOtherFacilityBeforeQueryingVisits() throws Exception {
        authenticate(UserRole.HUB_ADMIN, true);
        mvc.perform(get("/api/hub/visits").header(HttpHeaders.AUTHORIZATION, bearer(UserRole.HUB_ADMIN))
                .param("facilityId", "4"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        verifyNoInteractions(visits);
    }

    @Test
    @DisplayName("ADM-05 미지원 출입 이력 정렬 조건 거절")
    void rejectsUnsupportedVisitSort() throws Exception {
        authenticate(UserRole.CONTROL_ADMIN, true);
        mvc.perform(get("/api/admin/visits").header(HttpHeaders.AUTHORIZATION, bearer(UserRole.CONTROL_ADMIN))
                .param("sort", "unknown,ascending"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"));
        verifyNoInteractions(visits);
    }

    @Test
    @DisplayName("COM-01 날짜 필터를 KST 자정 기준으로 처리")
    void appliesSeoulDateBoundary() throws Exception {
        authenticate(UserRole.HUB_ADMIN, true);
        mvc.perform(get("/api/biosecurity-violations").header(HttpHeaders.AUTHORIZATION, bearer(UserRole.HUB_ADMIN))
                .param("fromDate", "2026-12-13").param("toDate", "2026-12-14"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty());
        TimeRange expected = new TimeRange(OffsetDateTime.parse("2026-12-13T00:00:00+09:00"),
                OffsetDateTime.parse("2026-12-15T00:00:00+09:00"), true);
        verify(violations).countViolations(FACILITY_ID, expected, null, null, null);
    }

    @Test
    @DisplayName("COM-03 필수 조치 입력 누락 시 필드 오류 응답")
    void rejectsEmptyReviewAction() throws Exception {
        mvc.perform(post("/api/biosecurity-violations/1/actions")
                .header(HttpHeaders.AUTHORIZATION, bearer(UserRole.HUB_ADMIN))
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.errors.length()").value(2));
        verifyNoInteractions(violations);
    }

    @Test
    @DisplayName("COM-03 이미 완료한 검토에 조치를 등록하면 409 응답")
    void rejectsActionOnCompletedViolation() throws Exception {
        authenticate(UserRole.CONTROL_ADMIN, true);
        when(violations.lockViolationForUpdate(1L))
                .thenReturn(Optional.of(new LockedViolation(1L, FACILITY_ID, "UNFULFILLED", "DONE")));
        mvc.perform(route("POST", "/api/biosecurity-violations/1/actions")
                .header(HttpHeaders.AUTHORIZATION, bearer(UserRole.CONTROL_ADMIN)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATE_CONFLICT"));
        verify(violations).lockViolationForUpdate(1L);
        verifyNoMoreInteractions(violations);
    }

    @Test
    @DisplayName("COM-03 검토 상태 변경과 조치 이력 등록 후 201 응답")
    void recordsActionForPendingViolation() throws Exception {
        authenticate(UserRole.CONTROL_ADMIN, true);
        when(violations.lockViolationForUpdate(1L))
                .thenReturn(Optional.of(new LockedViolation(1L, FACILITY_ID, "UNFULFILLED", "PENDING")));
        when(violations.insertAction(eq(1L), any(OffsetDateTime.class), eq(USER_ID), eq("RESTRICT_ENTRY"),
                eq("테스트 조치"), eq("DONE"), eq("VIOLATION"))).thenReturn(9L);
        when(violations.findUserName(USER_ID)).thenReturn("테스트 관리자");

        mvc.perform(route("POST", "/api/biosecurity-violations/1/actions")
                .header(HttpHeaders.AUTHORIZATION, bearer(UserRole.CONTROL_ADMIN)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.actionId").value(9))
                .andExpect(jsonPath("$.data.reviewStatus").value("DONE"))
                .andExpect(jsonPath("$.data.actorName").value("테스트 관리자"));

        InOrder writes = inOrder(violations);
        writes.verify(violations).lockViolationForUpdate(1L);
        writes.verify(violations).updateReviewState(eq(1L), eq("DONE"), eq(USER_ID), any(OffsetDateTime.class),
                eq("VIOLATION"), eq("테스트 조치"));
        writes.verify(violations).insertAction(eq(1L), any(OffsetDateTime.class), eq(USER_ID), eq("RESTRICT_ENTRY"),
                eq("테스트 조치"), eq("DONE"), eq("VIOLATION"));
    }

    @Test
    @DisplayName("COM-04 페이지 크기 100은 허용하고 101은 거절")
    void boundsNotificationPageSize() throws Exception {
        authenticate(UserRole.HUB_ADMIN, true);
        mvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, bearer(UserRole.HUB_ADMIN))
                .param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"));
        verifyNoInteractions(notifications);

        mvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, bearer(UserRole.HUB_ADMIN))
                .param("size", "100").param("unreadOnly", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pageInfo.size").value(100))
                .andExpect(jsonPath("$.data.items").isEmpty());
        verify(notifications).countNotifications(USER_ID, FACILITY_ID, "ALL", true);
    }

    @Test
    @DisplayName("COM-05 소속 시설의 알림을 로그인한 사용자만 읽음 처리")
    void marksNotificationReadForCurrentUser() throws Exception {
        authenticate(UserRole.HUB_ADMIN, true);
        when(notifications.findNotificationTarget(1L)).thenReturn(Optional.of(new NotificationTarget(1L, FACILITY_ID)));

        mvc.perform(patch("/api/notifications/1/read").header(HttpHeaders.AUTHORIZATION, bearer(UserRole.HUB_ADMIN)))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        verify(notifications).markAsReadIdempotent(eq(1L), eq(USER_ID), any(OffsetDateTime.class));
    }

    @Test
    @DisplayName("COM-05 타 시설 알림의 읽음 처리 거절")
    void rejectsReadForOtherFacilityNotification() throws Exception {
        authenticate(UserRole.HUB_ADMIN, true);
        when(notifications.findNotificationTarget(1L)).thenReturn(Optional.of(new NotificationTarget(1L, 4L)));

        mvc.perform(patch("/api/notifications/1/read").header(HttpHeaders.AUTHORIZATION, bearer(UserRole.HUB_ADMIN)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        verify(notifications).findNotificationTarget(1L);
        verifyNoMoreInteractions(notifications);
    }

    @Test
    @DisplayName("COM-04·05 축산관계시설 관리자는 담당 시설 범위로 알림 API 4개를 사용")
    void allowsLivestockAdministratorNotificationsInOwnFacility() throws Exception {
        authenticate(UserRole.LIVESTOCK_ADMIN, true);
        String token = bearer(UserRole.LIVESTOCK_ADMIN);
        when(notificationSseService.subscribe(any(), any())).thenReturn(new SseEmitter());
        when(notifications.findNotificationTarget(1L)).thenReturn(
                Optional.of(new NotificationTarget(1L, FACILITY_ID, NotificationAudience.FACILITY)));
        when(notifications.findNotificationTarget(2L)).thenReturn(
                Optional.of(new NotificationTarget(2L, FACILITY_ID, NotificationAudience.CONTROL)));

        mvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, token)).andExpect(status().isOk());
        mvc.perform(get("/api/notifications/stream").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk());
        mvc.perform(patch("/api/notifications/1/read").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isNoContent());
        mvc.perform(patch("/api/notifications/2/read").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/notifications/read-all").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isNoContent());

        verify(notifications).countNotifications(USER_ID, FACILITY_ID, "ALL", false);
        verify(notificationSseService).subscribe(new FacilityAccess.Scope(USER_ID, FACILITY_ID), null);
        verify(notifications).markAllAsReadInScope(eq(USER_ID), eq(FACILITY_ID), any(OffsetDateTime.class));
    }

    @Test
    @DisplayName("COM-04 등록이 해제된 축산관계시설 관리자는 기존 토큰으로 알림을 조회·구독할 수 없음")
    void rejectsDeactivatedLivestockAdministratorNotifications() throws Exception {
        authenticate(UserRole.LIVESTOCK_ADMIN, false);
        for (String path : List.of("/api/notifications", "/api/notifications/stream")) {
            mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer(UserRole.LIVESTOCK_ADMIN)))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(notifications, notificationSseService);
    }

    private MockHttpServletRequestBuilder route(String method, String path) {
        MockHttpServletRequestBuilder builder = request(HttpMethod.valueOf(method), path);
        if ("POST".equals(method)) {
            builder.contentType(MediaType.APPLICATION_JSON).content(ACTION);
        }
        return builder;
    }

    private String bearer(UserRole role) {
        return "Bearer " + tokens.issueAccessToken(USER_ID, role);
    }

    private void authenticate(UserRole role, boolean active) {
        UserAccount account = mock(UserAccount.class);
        when(account.getUserId()).thenReturn(USER_ID);
        when(account.getRole()).thenReturn(role);
        when(account.isActive()).thenReturn(active);
        if (role == UserRole.HUB_ADMIN || role == UserRole.LIVESTOCK_ADMIN) {
            Facility facility = mock(Facility.class);
            when(facility.getFacilityId()).thenReturn(FACILITY_ID);
            when(facility.getFacilityType()).thenReturn(
                    role == UserRole.HUB_ADMIN ? FacilityType.DISINFECTION_HUB : FacilityType.LIVESTOCK_FACILITY);
            when(facility.isActive()).thenReturn(true);
            when(account.getFacility()).thenReturn(facility);
        }
        when(accounts.findWithFacilityByUserId(USER_ID)).thenReturn(Optional.of(account));
    }
}
