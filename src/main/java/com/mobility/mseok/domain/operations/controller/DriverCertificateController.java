
package com.mobility.mseok.domain.operations.controller;

import java.time.LocalDate;
import java.util.Map;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.operations.service.CertificateService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.JwtTokenProvider;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "운전자 소독필증 조회", description = "운전자가 본인 차량의 소독필증을 조회합니다.")
@RestController
@RequestMapping("/api/me/disinfection-certificates")
@PreAuthorize("hasRole('DRIVER')")
@RequiredArgsConstructor
public class DriverCertificateController {

    private final CertificateService certificates;

    @Operation(summary = "내 소독필증 목록 조회 (DRV-03)", description = "본인 차량에 발급된 필증을 차량과 기간 조건으로 조회합니다.")
    @GetMapping
    public ApiResponse<Map<String, Object>> list(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Long vehicleId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(certificates.driverList(JwtTokenProvider.extractUserId(jwt), vehicleId, fromDate,
                toDate, page, size));
    }

    @Operation(summary = "내 차량의 최근 소독필증 조회 (DRV-04)", description = "선택한 본인 차량의 가장 최근 소독필증을 조회합니다.")
    @GetMapping("/latest")
    public ApiResponse<Map<String, Object>> latest(@AuthenticationPrincipal Jwt jwt, @RequestParam long vehicleId) {
        return ApiResponse.success(certificates.driverDetail(JwtTokenProvider.extractUserId(jwt), vehicleId, true));
    }

    @Operation(summary = "내 소독필증 상세 조회 (DRV-05)", description = "본인 차량의 개별 필증과 소독 시각, 유효기간을 조회합니다.")
    @GetMapping("/{certificateId}")
    public ApiResponse<Map<String, Object>> detail(@AuthenticationPrincipal Jwt jwt, @PathVariable long certificateId) {
        return ApiResponse
                .success(certificates.driverDetail(JwtTokenProvider.extractUserId(jwt), certificateId, false));
    }
}
