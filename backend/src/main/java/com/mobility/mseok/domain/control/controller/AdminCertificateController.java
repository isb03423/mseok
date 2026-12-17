package com.mobility.mseok.domain.control.controller;

import java.time.LocalDate;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.control.dto.AdminCertificateDetailResponse;
import com.mobility.mseok.domain.control.dto.AdminCertificateListResponse;
import com.mobility.mseok.domain.control.service.AdminCertificateService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "통합관제 소독필증 조회", description = "관할 소독필증 목록 및 상세 조회(ADM-11, ADM-12)")
@RestController
@RequestMapping("/api/admin/disinfection-certificates")
@RequiredArgsConstructor
public class AdminCertificateController {

    private final FacilityAccess facilityAccess;
    private final AdminCertificateService certificateService;

    @Operation(summary = "관할 소독필증 목록 및 KPI 요약 조회(ADM-11)")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @GetMapping
    public ApiResponse<AdminCertificateListResponse> getCertificates(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) Long facilityId,
            @RequestParam(name = "region", required = false) List<String> regions,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "ALL") String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        facilityAccess.resolve(jwt);
        return ApiResponse.success(certificateService.getCertificates(
                fromDate, toDate, facilityId, regions, keyword, status, page, size));
    }

    @Operation(summary = "관할 소독필증 상세 조회(ADM-12)")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @GetMapping("/{certificateId}")
    public ApiResponse<AdminCertificateDetailResponse> getCertificateDetail(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable long certificateId) {
        facilityAccess.resolve(jwt);
        return ApiResponse.success(certificateService.getCertificateDetail(certificateId));
    }
}
