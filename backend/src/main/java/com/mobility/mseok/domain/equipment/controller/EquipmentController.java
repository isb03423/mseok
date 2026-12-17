
package com.mobility.mseok.domain.equipment.controller;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.equipment.dto.EquipmentRequests.Inspection;
import com.mobility.mseok.domain.equipment.dto.EquipmentRequests.Maintenance;
import com.mobility.mseok.domain.equipment.dto.EquipmentRequests.Metric;
import com.mobility.mseok.domain.equipment.dto.EquipmentRequests.PredictionStatus;
import com.mobility.mseok.domain.equipment.service.EquipmentService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "거점 설비 관리", description = "소독설비의 계측, 고장 예측, 점검 계획과 정비 이력을 관리합니다.")
@RestController
@RequestMapping("/api/hub/equipments")
@PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN')")
@RequiredArgsConstructor
public class EquipmentController {

    private final EquipmentService equipment;
    private final FacilityAccess access;

    @Operation(summary = "설비 모니터링 현황 조회 (EQP-01)", description = "설비별 최신 계측값과 운전 상태, 최근 알림을 조회합니다.")
    @GetMapping("/monitoring")
    public ApiResponse<Map<String, Object>> monitoring(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Long facilityId) {
        return ApiResponse.success(equipment.monitoring(access.resolve(jwt).restrict(facilityId)));
    }

    @Operation(summary = "설비 계측 이력 조회 (EQP-02)", description = "센서 종류, 조회 기간과 집계 간격을 지정해 계측값 추이를 조회합니다.")
    @GetMapping("/{equipmentId}/telemetry")
    public ApiResponse<Map<String, Object>> telemetry(@AuthenticationPrincipal Jwt jwt, @PathVariable long equipmentId,
            @RequestParam Metric metric,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(defaultValue = "5m") String interval) {
        return ApiResponse.success(equipment.telemetry(access.resolve(jwt).facilityId(), equipmentId, metric, from, to,
                interval));
    }

    @Operation(summary = "설비 고장 예측 현황 조회 (EQP-03)", description = "설비별 저장된 최근 예측 결과와 점검 예정일을 조회합니다.")
    @GetMapping("/predictive-maintenance")
    public ApiResponse<Map<String, Object>> predictable(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Long facilityId,
            @RequestParam(defaultValue = "ALL") PredictionStatus status) {
        return ApiResponse.success(equipment.predictive(access.resolve(jwt).restrict(facilityId), status));
    }

    @Operation(summary = "설비 고장 예측 상세 조회 (EQP-04)", description = "선택한 설비의 계측 이력을 예측 서비스에 전달해 잔여 수명과 고장 위험을 조회합니다.")
    @GetMapping("/{equipmentId}/predictive-maintenance")
    public ApiResponse<Map<String, Object>> prediction(@AuthenticationPrincipal Jwt jwt, @PathVariable long equipmentId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {
        return ApiResponse
                .success(equipment.prediction(access.resolve(jwt).facilityId(), equipmentId, fromDate, toDate));
    }

    @Operation(summary = "설비 점검 계획 등록 (EQP-05)", description = "선택한 설비에 점검 예정일과 담당자를 등록합니다.")
    @PostMapping("/{equipmentId}/inspection-plans")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Map<String, Object>> inspection(@AuthenticationPrincipal Jwt jwt, @PathVariable long equipmentId,
            @Valid @RequestBody Inspection request) {
        return ApiResponse.success(equipment.inspection(access.resolve(jwt), equipmentId, request));
    }

    @Operation(summary = "설비 정비 이력 조회 (EQP-06)", description = "선택한 설비의 날짜별 정비 작업과 처리 결과를 조회합니다.")
    @GetMapping("/{equipmentId}/maintenances")
    public ApiResponse<Map<String, Object>> maintenances(@AuthenticationPrincipal Jwt jwt,
            @PathVariable long equipmentId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse
                .success(equipment.maintenanceList(access.resolve(jwt).facilityId(), equipmentId, page, size));
    }

    @Operation(summary = "설비 정비 이력 등록 (EQP-07)", description = "선택한 설비의 정비 일자, 작업 내역과 처리 결과를 기록합니다.")
    @PostMapping("/{equipmentId}/maintenances")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Map<String, Object>> maintenance(@AuthenticationPrincipal Jwt jwt,
            @PathVariable long equipmentId,
            @Valid @RequestBody Maintenance request) {
        return ApiResponse.success(equipment.maintenance(access.resolve(jwt), equipmentId, request));
    }
}
