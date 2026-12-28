package com.mobility.mseok.domain.control.controller;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.control.dto.AdminRouteVehicleListResponse;
import com.mobility.mseok.domain.control.dto.AdminVehicleGpsTracksResponse;
import com.mobility.mseok.domain.control.service.AdminGpsService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "차량 이동 경로 조회", description = "차량 이동 경로 조회(ADM-08)")
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminGpsController {

    private final FacilityAccess facilityAccess;
    private final AdminGpsService gpsService;
    @Operation(summary = "이동 경로 검색 차량 목록", description = "기간 내 방문 시설 지역과 차량번호로 검색합니다.")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @GetMapping("/gps/route-vehicles")
    public ApiResponse<AdminRouteVehicleListResponse> getRouteVehicles(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String from, @RequestParam(required = false) String to,
            @RequestParam(required = false) String region, @RequestParam(required = false) String plateNumber,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        facilityAccess.resolve(jwt);
        return ApiResponse.success(gpsService.getRouteVehicles(from, to, region, plateNumber, page, size));
    }

    @Operation(summary = "차량 이동 경로 및 방역 연계 이벤트 조회(ADM-08)")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @GetMapping("/vehicles/{vehicleId}/gps-tracks")
    public ApiResponse<AdminVehicleGpsTracksResponse> getVehicleGpsTracks(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable long vehicleId,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String region) {
        facilityAccess.resolve(jwt);
        return ApiResponse.success(gpsService.getVehicleGpsTracks(vehicleId, from, to, region));
    }
}
