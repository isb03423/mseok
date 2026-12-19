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

import com.mobility.mseok.domain.control.dto.AdminDashboardResponse;
import com.mobility.mseok.domain.control.dto.AdminStatisticsResponse;
import com.mobility.mseok.domain.control.dto.AdminViolationSummaryResponse;
import com.mobility.mseok.domain.control.service.AdminAnalyticsService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "통합관제 현황 및 통계", description = "통합관제 대시보드·방역 미이행 요약·통계 조회(ADM-01, ADM-13, ADM-14). "
        + "미인식 기록은 목록과 출입 집계에서 제외하며 정정된 번호판을 우선 표시합니다.")
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminAnalyticsController {

    private final FacilityAccess facilityAccess;
    private final AdminAnalyticsService analyticsService;

    @Operation(summary = "전국 축산방역 종합현황 대시보드 조회(ADM-01)")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @GetMapping("/dashboard")
    public ApiResponse<AdminDashboardResponse> getAdminDashboard(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String region,
            @RequestParam(defaultValue = "7D") String statsPeriod,
            @RequestParam(defaultValue = "ENTRIES") String statsMetric) {
        facilityAccess.resolve(jwt);
        return ApiResponse.success(analyticsService.getAdminDashboard(region, statsPeriod, statsMetric));
    }

    @Operation(summary = "통합관제 방역 미이행 KPI 및 유형별 현황 조회(ADM-13)")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @GetMapping("/biosecurity-violations/summary")
    public ApiResponse<AdminViolationSummaryResponse> getViolationSummary(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) String region) {
        facilityAccess.resolve(jwt);
        return ApiResponse.success(analyticsService.getViolationSummary(fromDate, toDate, region));
    }

    @Operation(summary = "기간별·지역별 방역 통계 조회(ADM-14)")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @GetMapping("/biosecurity-statistics")
    public ApiResponse<AdminStatisticsResponse> getBiosecurityStatistics(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "DAILY") String granularity,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) String region) {
        facilityAccess.resolve(jwt);
        return ApiResponse.success(analyticsService.getBiosecurityStatistics(granularity, fromDate, toDate, region));
    }
}
