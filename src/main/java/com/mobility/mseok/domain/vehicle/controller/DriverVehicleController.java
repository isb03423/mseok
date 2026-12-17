package com.mobility.mseok.domain.vehicle.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.vehicle.dto.MyVehiclesResponse;
import com.mobility.mseok.domain.vehicle.dto.VehicleRegisterRequest;
import com.mobility.mseok.domain.vehicle.dto.VehicleResponse;
import com.mobility.mseok.domain.vehicle.service.DriverVehicleService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.JwtTokenProvider;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "운전자 차량 관리", description = "운전자 본인 차량 조회·등록(API-01, API-02)")
@RestController
@RequestMapping("/api/me/vehicles")
@RequiredArgsConstructor
public class DriverVehicleController {

    private final DriverVehicleService driverVehicleService;

    @Operation(summary = "본인 차량 등록 여부 확인(API-01)", description = "본인 차량 목록과 등록 여부를 조회합니다. 타인 차량은 응답에서 제외합니다.")
    @PreAuthorize("hasRole('DRIVER')")
    @GetMapping
    public ApiResponse<MyVehiclesResponse> getMyVehicles(@AuthenticationPrincipal Jwt jwt,
            @Parameter(description = "등록 여부를 확인할 차량번호(선택)") @RequestParam(required = false) String plateNumber) {
        Long userId = JwtTokenProvider.extractUserId(jwt);
        return ApiResponse.success(driverVehicleService.getMyVehicles(userId, plateNumber));
    }

    @Operation(summary = "본인 차량 등록(API-02)", description = "로그인한 운전자의 차량을 등록합니다. 이미 등록된 차량번호는 409 Conflict를 반환합니다.")
    @PreAuthorize("hasRole('DRIVER')")
    @PostMapping
    public ResponseEntity<ApiResponse<VehicleResponse>> registerMyVehicle(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody VehicleRegisterRequest request) {
        Long userId = JwtTokenProvider.extractUserId(jwt);
        VehicleResponse response = driverVehicleService.registerMyVehicle(userId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(response));
    }
}
