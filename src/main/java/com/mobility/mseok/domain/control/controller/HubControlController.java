package com.mobility.mseok.domain.control.controller;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.control.dto.HubDashboardResponse;
import com.mobility.mseok.domain.control.dto.HubViolationSummaryResponse;
import com.mobility.mseok.domain.control.dto.HubVisitListResponse;
import com.mobility.mseok.domain.control.service.HubDashboardService;
import com.mobility.mseok.domain.control.service.VisitService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "거점 방역 관제", description = "거점소독시설 대시보드·출입 이력·방역 미이행 현황(HUB-01, HUB-11, HUB-16). "
        + "미인식 기록은 목록과 출입 집계에서 제외하며 정정된 번호판을 우선 표시합니다.")
@RestController
@RequestMapping("/api/hub")
@RequiredArgsConstructor
public class HubControlController {

    private final FacilityAccess facilityAccess;
    private final HubDashboardService hubDashboardService;
    private final VisitService visitService;

    @Operation(summary = "거점소독시설 종합현황 대시보드 조회(HUB-01)")
    @PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN')")
    @GetMapping("/dashboard")
    public ApiResponse<HubDashboardResponse> getHubDashboard(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long facilityId) {
        FacilityAccess.Scope scope = facilityAccess.resolve(jwt);
        return ApiResponse.success(hubDashboardService.getHubDashboard(scope, date, facilityId));
    }

    @Operation(summary = "담당 시설 차량 출입 이력 및 KPI 조회(HUB-11)")
    @PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN')")
    @GetMapping("/visits")
    public ApiResponse<HubVisitListResponse> getHubVisits(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Long facilityId,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String facilityType,
            @RequestParam(required = false) String region,
            @RequestParam(required = false) String facilityName,
            @RequestParam(required = false) String plateNumber,
            @RequestParam(defaultValue = "ALL") String disinfectionStatus,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        FacilityAccess.Scope scope = facilityAccess.resolve(jwt);
        return ApiResponse.success(visitService.getHubVisits(
                scope, facilityId, from, to, facilityType, region, facilityName,
                plateNumber, disinfectionStatus, sort, page, size));
    }

    @Operation(summary = "거점 방역 미이행 탐지 현황 및 추이 조회(HUB-16)")
    @PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN')")
    @GetMapping("/biosecurity-violations/summary")
    public ApiResponse<HubViolationSummaryResponse> getHubViolationSummary(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Long facilityId,
            @RequestParam(defaultValue = "7") int days) {
        FacilityAccess.Scope scope = facilityAccess.resolve(jwt);
        return ApiResponse.success(hubDashboardService.getHubViolationSummary(scope, facilityId, days));
    }
}
