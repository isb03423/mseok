package com.mobility.mseok.domain.control.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.control.dto.AdminFacilityDetailResponse;
import com.mobility.mseok.domain.control.dto.AdminFacilityListResponse;
import com.mobility.mseok.domain.control.service.AdminFacilityService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "통합관제 방역시설 조회", description = "방역시설 현황·지도·상세 조회(ADM-09, ADM-10)")
@RestController
@RequestMapping("/api/admin/facilities")
@RequiredArgsConstructor
public class AdminFacilityController {

    private final FacilityAccess facilityAccess;
    private final AdminFacilityService facilityService;

    @Operation(summary = "방역시설(거점소독시설·통제초소) 현황·지도·목록 조회(ADM-09)")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @GetMapping
    public ApiResponse<AdminFacilityListResponse> getFacilities(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String facilityType,
            @RequestParam(required = false) String region,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String operationalStatus,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        facilityAccess.resolve(jwt);
        return ApiResponse.success(facilityService.getFacilities(
                facilityType, region, keyword, operationalStatus, page, size));
    }

    @Operation(summary = "농식품 공공데이터 포털의 방역시설 목록 동기화")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @PostMapping("/sync")
    public ApiResponse<AdminFacilityService.SyncResult> syncFacilities(
            @AuthenticationPrincipal Jwt jwt, @RequestParam String facilityType) {
        facilityAccess.resolve(jwt);
        return ApiResponse.success(facilityService.syncFacilities(facilityType));
    }

    @Operation(summary = "방역시설 상세 정보 조회(ADM-10)")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @GetMapping("/{facilityId}")
    public ApiResponse<AdminFacilityDetailResponse> getFacilityDetail(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable long facilityId) {
        facilityAccess.resolve(jwt);
        return ApiResponse.success(facilityService.getFacilityDetail(facilityId));
    }
}
