
package com.mobility.mseok.domain.operations.controller;

import java.time.LocalDate;
import java.util.Map;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.operations.dto.OperationRequests.Reprint;
import com.mobility.mseok.domain.operations.service.CertificateService;
import com.mobility.mseok.domain.operations.service.CertificateWorkbook;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "거점 소독필증 관리", description = "담당 시설의 소독필증을 조회하고 재출력하거나 엑셀로 내려받습니다.")
@RestController
@RequestMapping("/api/hub/disinfection-certificates")
@PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN')")
@RequiredArgsConstructor
public class HubCertificateController {

    private static final MediaType XLSX = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private final CertificateService certificates;
    private final FacilityAccess access;

    @Operation(summary = "거점 소독필증 목록 조회 (HUB-12)", description = "기간, 소독 완료 여부와 차량번호 조건으로 필증 목록과 집계를 조회합니다.")
    @GetMapping
    public ApiResponse<Map<String, Object>> list(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Long facilityId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "ALL") String completed, @RequestParam(required = false) String plateNumber,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(certificates.hubList(access.resolve(jwt).restrict(facilityId), fromDate,
                toDate, completed, plateNumber, page, size));
    }

    @Operation(summary = "거점 소독필증 상세 조회 (HUB-13)", description = "차량번호, 소독 시각, 유효기간과 QR 코드에 사용할 값을 조회합니다.")
    @GetMapping("/{certificateId}")
    public ApiResponse<Map<String, Object>> detail(@AuthenticationPrincipal Jwt jwt, @PathVariable long certificateId) {
        return ApiResponse.success(certificates.hubDetail(access.resolve(jwt).facilityId(), certificateId));
    }

    @Operation(summary = "소독필증 재출력 (HUB-14)", description = "필증 재출력 이력을 기록하고 인쇄에 필요한 내용을 반환합니다.")
    @PostMapping("/{certificateId}/reprint")
    public ApiResponse<Map<String, Object>> reprint(@AuthenticationPrincipal Jwt jwt, @PathVariable long certificateId,
            @Valid @RequestBody(required = false) Reprint request) {
        return ApiResponse.success(certificates.reprint(access.resolve(jwt), certificateId,
                request == null ? null : request.reason()));
    }

    @Operation(summary = "소독필증 엑셀 다운로드 (HUB-15)", description = "조회 조건에 맞는 소독필증을 엑셀 파일로 내려받습니다.")
    @GetMapping("/export")
    public ResponseEntity<byte[]> export(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Long facilityId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "ALL") String completed, @RequestParam(required = false) String plateNumber) {
        byte[] file = CertificateWorkbook.write(certificates.export(access.resolve(jwt).restrict(facilityId),
                fromDate, toDate, completed, plateNumber));
        return ResponseEntity.ok().contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"disinfection-certificates.xlsx\"")
                .body(file);
    }
}
