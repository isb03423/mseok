package com.mobility.mseok.domain.control.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.control.dto.AdminVisitListResponse;
import com.mobility.mseok.domain.control.service.VisitService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "통합관제 출입 이력", description = "전국·관할 차량 출입 이력 목록 및 KPI 조회(ADM-05)")
@RestController
@RequestMapping("/api/admin/visits")
@RequiredArgsConstructor
public class AdminVisitController {

    private final FacilityAccess facilityAccess;
    private final VisitService visitService;

    @Operation(summary = "전국·관할 차량 출입 이력 목록 및 KPI 조회(ADM-05)", description = "미인식 기록은 제외하며 정정된 번호판을 우선 표시합니다.")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @GetMapping
    public ApiResponse<AdminVisitListResponse> getAdminVisits(
            @AuthenticationPrincipal Jwt jwt,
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
        facilityAccess.resolve(jwt);
        return ApiResponse.success(visitService.getAdminVisits(
                from, to, facilityType, region, facilityName, plateNumber,
                disinfectionStatus, sort, page, size));
    }
}
