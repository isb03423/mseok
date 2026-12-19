package com.mobility.mseok.domain.vehicle.controller;

import java.util.List;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.vehicle.dto.TravelPlanRequest;
import com.mobility.mseok.domain.vehicle.dto.TravelPlanResponse;
import com.mobility.mseok.domain.vehicle.service.DriverTravelPlanService;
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

    @Operation(summary = "본인 차량의 현재 운행 경로 목록")
    @GetMapping("/travel-plans")
    public ApiResponse<List<TravelPlanResponse>> getActivePlans(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.success(service.activePlans(JwtTokenProvider.extractUserId(jwt)));
    }

    @Operation(summary = "출발지·목적지 등록 및 운행 시작")
    @PostMapping("/vehicles/{vehicleId}/travel-plan")
    public ApiResponse<TravelPlanResponse> start(@AuthenticationPrincipal Jwt jwt, @PathVariable long vehicleId,
            @Valid @RequestBody TravelPlanRequest request) {
        return ApiResponse.success(service.start(JwtTokenProvider.extractUserId(jwt), vehicleId, request));
    }

    @Operation(summary = "이동경로 운행 종료")
    @PostMapping("/vehicles/{vehicleId}/travel-plan/{planId}/finish")
    public ApiResponse<TravelPlanResponse> finish(@AuthenticationPrincipal Jwt jwt, @PathVariable long vehicleId,
            @PathVariable long planId) {
        return ApiResponse.success(service.finish(JwtTokenProvider.extractUserId(jwt), vehicleId, planId));
    }
}
