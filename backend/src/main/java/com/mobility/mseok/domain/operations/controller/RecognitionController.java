
package com.mobility.mseok.domain.operations.controller;

import java.time.LocalDate;
import java.time.OffsetDateTime;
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

import com.mobility.mseok.domain.operations.service.FieldServiceClient;
import com.mobility.mseok.domain.operations.service.RecognitionQueryService;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "거점 번호판 인식", description = "카메라가 인식한 차량번호 이벤트와 인식 이력을 조회합니다.")
@RestController
@RequestMapping("/api/hub")
@PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN')")
@RequiredArgsConstructor
public class RecognitionController {

    private final RecognitionQueryService recognitions;
    private final FacilityAccess access;
    private final FieldServiceClient field;

    @Operation(summary = "번호판 인식 이벤트 조회 (HUB-04)", description = "인식 시각과 마지막 이벤트 ID를 기준으로 다음 번호판 이벤트를 조회합니다.")
    @GetMapping("/plate-events")
    public ApiResponse<Map<String, Object>> events(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Long facilityId, @RequestParam(required = false) String cameraId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime since,
            @RequestParam(required = false) Long afterEventId) {
        Long facility = access.resolve(jwt).restrict(facilityId);
        String cameraCode = cameraId;
        if (cameraId != null && cameraId.matches("[0-9]{1,18}")) {
            if (facility == null) {
                throw new BusinessException(ErrorCode.INVALID_INPUT, "카메라가 설치된 시설을 선택해 주세요.");
            }
            cameraCode = field.cameraCode(facility, Long.parseLong(cameraId));
        }
        return ApiResponse.success(recognitions.events(facility, cameraCode, since, afterEventId));
    }

    @Operation(summary = "번호판 인식 이력 목록 조회 (HUB-05)", description = "기간과 처리 상태에 따라 번호판 인식 이력을 조회합니다.")
    @GetMapping("/plate-recognitions")
    public ApiResponse<Map<String, Object>> list(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "ALL") String status,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(recognitions.list(access.resolve(jwt).facilityId(), fromDate, toDate,
                status, page, size));
    }

    @Operation(summary = "번호판 인식 이력 상세 조회 (HUB-06)", description = "인식 번호와 정정 번호, 신뢰도 및 연결된 출입·필증 정보를 조회합니다.")
    @GetMapping("/plate-recognitions/{recognitionId}")
    public ApiResponse<Map<String, Object>> detail(@AuthenticationPrincipal Jwt jwt, @PathVariable long recognitionId) {
        return ApiResponse.success(recognitions.detail(access.resolve(jwt).facilityId(), recognitionId));
    }
}
