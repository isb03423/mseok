package com.mobility.mseok.domain.control.controller;

import java.util.List;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.mobility.mseok.domain.control.dto.AdminGpsRealtimeResponse;
import com.mobility.mseok.domain.control.dto.AdminGpsVehicleDetailResponse;
import com.mobility.mseok.domain.control.dto.AdminRouteVehicleListResponse;
import com.mobility.mseok.domain.control.dto.AdminVehicleGpsTracksResponse;
import com.mobility.mseok.domain.control.service.AdminGpsService;
import com.mobility.mseok.domain.control.service.GpsRealtimeStream;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "통합관제 GPS 조회", description = "실시간 GPS 관제 및 이동 경로 조회(ADM-06~08)")
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminGpsController {

    private final FacilityAccess facilityAccess;
    private final AdminGpsService gpsService;
    private final GpsRealtimeStream gpsStream;

    @Operation(summary = "실시간 GPS 갱신 구독(SSE)")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @GetMapping(value = "/gps/realtime/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> streamGps(@AuthenticationPrincipal Jwt jwt) {
        facilityAccess.resolve(jwt);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().noTransform())
                .header("X-Accel-Buffering", "no")
                .body(gpsStream.subscribe(jwt.getExpiresAt()));
    }

    @Operation(summary = "실시간 GPS 관제 현황 및 차량 위치 목록 조회(ADM-06)")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @GetMapping("/gps/realtime")
    public ApiResponse<AdminGpsRealtimeResponse> getRealtimeGps(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) List<String> statuses,
            @RequestParam(required = false) String plateNumber,
            @RequestParam(required = false) String region,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        facilityAccess.resolve(jwt);
        return ApiResponse.success(gpsService.getRealtimeGps(statuses, plateNumber, region, page, size));
    }

    @Operation(summary = "선택 차량 실시간 GPS 상세 및 최근 속도 추이 조회(ADM-07)")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @GetMapping("/gps/realtime/{vehicleId}")
    public ApiResponse<AdminGpsVehicleDetailResponse> getRealtimeVehicleDetail(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable long vehicleId,
            @RequestParam(defaultValue = "3") int hours) {
        facilityAccess.resolve(jwt);
        return ApiResponse.success(gpsService.getRealtimeVehicleDetail(vehicleId, hours));
    }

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
