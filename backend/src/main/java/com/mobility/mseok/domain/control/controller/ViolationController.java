package com.mobility.mseok.domain.control.controller;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.control.dto.ViolationActionCreateRequest;
import com.mobility.mseok.domain.control.dto.ViolationActionResponse;
import com.mobility.mseok.domain.control.dto.ViolationDetailResponse;
import com.mobility.mseok.domain.control.dto.ViolationListResponse;
import com.mobility.mseok.domain.control.service.ViolationService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "방역 미이행 조회 및 조치", description = "방역 미이행 의심 조회 및 조치(COM-01~03)")
@RestController
@RequestMapping("/api/biosecurity-violations")
@RequiredArgsConstructor
public class ViolationController {

    private final FacilityAccess facilityAccess;
    private final ViolationService violationService;

    @Operation(summary = "방역 미이행 의심 목록 조회(COM-01)", description = "번호판 미인식 기록은 제외하며 정정된 번호판을 우선 표시합니다.")
    @PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN')")
    @GetMapping
    public ApiResponse<ViolationListResponse> getViolations(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Long facilityId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) String violationType,
            @RequestParam(required = false) String reviewStatus,
            @RequestParam(required = false) String plateNumber,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        FacilityAccess.Scope scope = facilityAccess.resolve(jwt);
        return ApiResponse.success(violationService.getViolations(
                scope, facilityId, fromDate, toDate, violationType, reviewStatus, plateNumber, page, size));
    }

    @Operation(summary = "방역 미이행 탐지 상세 및 조치 이력 조회(COM-02)")
    @PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN')")
    @GetMapping("/{violationId}")
    public ApiResponse<ViolationDetailResponse> getViolationDetail(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable long violationId) {
        FacilityAccess.Scope scope = facilityAccess.resolve(jwt);
        return ApiResponse.success(violationService.getViolationDetail(scope, violationId));
    }

    @Operation(summary = "방역 미이행 조치 등록 및 검토 상태 변경(COM-03)")
    @PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN')")
    @PostMapping("/{violationId}/actions")
    public ResponseEntity<ApiResponse<ViolationActionResponse>> registerAction(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable long violationId,
            @Valid @RequestBody ViolationActionCreateRequest request) {
        FacilityAccess.Scope scope = facilityAccess.resolve(jwt);
        ViolationActionResponse response = violationService.registerAction(scope, violationId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(response));
    }
}
