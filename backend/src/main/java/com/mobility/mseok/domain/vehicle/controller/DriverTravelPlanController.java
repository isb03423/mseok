package com.mobility.mseok.domain.vehicle.controller;

import java.util.List;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.mobility.mseok.domain.control.dto.GpsTrackIngestRequest;
import com.mobility.mseok.domain.control.dto.GpsTrackIngestResponse;
import com.mobility.mseok.domain.vehicle.dto.NextDestinationRequest;
import com.mobility.mseok.domain.vehicle.dto.TravelFacilitiesResponse;
import com.mobility.mseok.domain.vehicle.dto.TravelPlanRequest;
import com.mobility.mseok.domain.vehicle.dto.TravelPlanResponse;
import com.mobility.mseok.domain.vehicle.service.DriverTravelPlanService;
import com.mobility.mseok.domain.vehicle.service.DriverTravelPlanStream;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.JwtTokenProvider;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "운전자 이동경로", description = "본인 차량의 이동경로 사전 등록 및 운행 종료")
@RestController
@RequestMapping("/api/me")
@PreAuthorize("hasRole('DRIVER')")
@RequiredArgsConstructor
public class DriverTravelPlanController {

    private final DriverTravelPlanService service;
    private final DriverTravelPlanStream stream;

    @Operation(summary = "본인 차량의 운행 상태 변경 및 소독필증 발급 구독(SSE)")
    @GetMapping(value = "/travel-plans/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> streamPlans(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().noTransform())
                .header("X-Accel-Buffering", "no")
                .body(stream.subscribe(JwtTokenProvider.extractUserId(jwt), jwt.getExpiresAt()));
    }

    @Operation(summary = "본인 차량의 현재 운행 경로 목록")
    @GetMapping("/travel-plans")
    public ApiResponse<List<TravelPlanResponse>> getActivePlans(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.success(service.activePlans(JwtTokenProvider.extractUserId(jwt)));
    }

    @Operation(summary = "본인 차량의 현재 또는 마지막 운행 상태")
    @GetMapping("/vehicles/{vehicleId}/travel-plan")
    public ApiResponse<TravelPlanResponse> current(@AuthenticationPrincipal Jwt jwt, @PathVariable long vehicleId) {
        return ApiResponse.success(service.current(JwtTokenProvider.extractUserId(jwt), vehicleId));
    }

    @Operation(summary = "운행 출발지(거점소독시설)·도착지(축산관계시설) 선택 목록")
    @GetMapping("/travel-facilities")
    public ApiResponse<TravelFacilitiesResponse> facilities() {
        return ApiResponse.success(service.facilities());
    }

    @Operation(summary = "운행 시작 (출발지·도착지 시설 선택 필수)")
    @PostMapping("/vehicles/{vehicleId}/travel-plan")
    public ApiResponse<TravelPlanResponse> start(@AuthenticationPrincipal Jwt jwt, @PathVariable long vehicleId,
            @Valid @RequestBody TravelPlanRequest request) {
        return ApiResponse.success(service.start(JwtTokenProvider.extractUserId(jwt), vehicleId, request));
    }

    @Operation(summary = "진입 승인 후 다음 운행 도착지 선택", description = "본인 차량이 목적지에 진입해 필증을 사용한 경우에만"
            + " 이전 운행을 종료하고 해당 시설에서 다음 운행을 시작합니다. 이미 변경된 운행은 409를 반환합니다.")
    @PostMapping("/vehicles/{vehicleId}/travel-plan/{planId}/next")
    public ApiResponse<TravelPlanResponse> next(@AuthenticationPrincipal Jwt jwt, @PathVariable long vehicleId,
            @PathVariable long planId, @Valid @RequestBody NextDestinationRequest request) {
        return ApiResponse.success(service.startNext(JwtTokenProvider.extractUserId(jwt), vehicleId, planId,
                request.destinationFacilityId()));
    }

    @Operation(summary = "운행 중인 본인 차량의 브라우저 GPS 위치 등록")
    @PostMapping("/travel-plans/{planId}/gps-tracks")
    public ApiResponse<GpsTrackIngestResponse> recordGps(@AuthenticationPrincipal Jwt jwt, @PathVariable long planId,
            @Valid @RequestBody GpsTrackIngestRequest request) {
        return ApiResponse.success(service.recordGps(JwtTokenProvider.extractUserId(jwt), planId, request));
    }

    @Operation(summary = "이동경로 운행 종료")
    @PostMapping("/vehicles/{vehicleId}/travel-plan/{planId}/finish")
    public ApiResponse<TravelPlanResponse> finish(@AuthenticationPrincipal Jwt jwt, @PathVariable long vehicleId,
            @PathVariable long planId) {
        return ApiResponse.success(service.finish(JwtTokenProvider.extractUserId(jwt), vehicleId, planId));
    }
}
