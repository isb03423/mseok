package com.mobility.mseok.domain.control.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.control.dto.AdminVehicleDetailResponse;
import com.mobility.mseok.domain.control.dto.AdminVehicleListResponse;
import com.mobility.mseok.domain.control.dto.VehicleVisitListResponse;
import com.mobility.mseok.domain.control.service.AdminVehicleService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "등록 차량 조회", description = "등록 차량 목록·상세 및 출입 이력 조회(ADM-02~04)")
@RestController
@RequestMapping("/api/admin/vehicles")
@RequiredArgsConstructor
public class AdminVehicleController {

    private final FacilityAccess facilityAccess;
    private final AdminVehicleService vehicleService;

    @Operation(summary = "등록 차량 목록 및 KPI 요약 조회(ADM-02)")
    @PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN')")
    @GetMapping
    public ApiResponse<AdminVehicleListResponse> getVehicles(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String region,
            @RequestParam(required = false) String vehicleClass,
            @RequestParam(required = false) String vehicleType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Boolean gpsEquipped,
            @RequestParam(required = false) String plateNumber,
            @RequestParam(required = false) String registeredFrom,
            @RequestParam(required = false) String registeredTo,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        FacilityAccess.Scope scope = facilityAccess.resolve(jwt);
        return ApiResponse.success(vehicleService.getVehicles(
                scope, region, vehicleClass, vehicleType, status, gpsEquipped,
                plateNumber, registeredFrom, registeredTo, sort, page, size));
    }

    @Operation(summary = "등록 차량 상세정보 및 최근 이력 조회(ADM-03)")
    @PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN')")
    @GetMapping("/{vehicleId}")
    public ApiResponse<AdminVehicleDetailResponse> getVehicleDetail(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable long vehicleId) {
        FacilityAccess.Scope scope = facilityAccess.resolve(jwt);
        return ApiResponse.success(vehicleService.getVehicleDetail(scope, vehicleId));
    }

    @Operation(summary = "차량별 출입 및 방역 이력 조회(ADM-04)")
    @PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN')")
    @GetMapping("/{vehicleId}/visits")
    public ApiResponse<VehicleVisitListResponse> getVehicleVisits(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable long vehicleId,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        FacilityAccess.Scope scope = facilityAccess.resolve(jwt);
        return ApiResponse.success(vehicleService.getVehicleVisits(scope, vehicleId, from, to, page, size));
    }
}
