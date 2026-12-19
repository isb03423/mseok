package com.mobility.mseok.domain.control.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.control.dto.AdminCertificateDetailResponse;
import com.mobility.mseok.domain.control.service.AdminCertificateService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "통합관제 소독필증 조회", description = "관할 소독필증 상세 및 개인정보 조회(ADM-12)")
@RestController
@RequestMapping("/api/admin/disinfection-certificates")
@RequiredArgsConstructor
public class AdminCertificateController {

    private final FacilityAccess facilityAccess;
    private final AdminCertificateService certificateService;

    @Operation(summary = "관할 소독필증 상세 조회(ADM-12)")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @GetMapping("/{certificateId}")
    public ApiResponse<AdminCertificateDetailResponse> getCertificateDetail(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable long certificateId) {
        facilityAccess.resolve(jwt);
        return ApiResponse.success(certificateService.getCertificateDetail(certificateId));
    }

    @Operation(summary = "통합관리자 소독필증 개인정보 확인")
    @PreAuthorize("hasRole('CONTROL_ADMIN')")
    @GetMapping("/{certificateId}/personal-information")
    public ResponseEntity<ApiResponse<AdminCertificateService.DriverPersonalInformation>> getPersonalInformation(
            @AuthenticationPrincipal Jwt jwt, @PathVariable long certificateId) {
        facilityAccess.resolve(jwt);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(certificateService.getDriverPersonalInformation(certificateId)));
    }
}
