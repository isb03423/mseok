package com.mobility.mseok.domain.operations.controller;

import java.util.Map;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.operations.dto.OperationRequests.ArrivalDecision;
import com.mobility.mseok.domain.operations.service.CertificateService;
import com.mobility.mseok.domain.operations.service.LivestockVisitService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "축산관계시설 출입통제", description = "담당 시설의 도착 차량과 소독필증을 조회하고 진입을 승인·거절합니다.")
@RestController
@RequestMapping("/api/livestock")
@PreAuthorize("hasRole('LIVESTOCK_ADMIN')")
@RequiredArgsConstructor
public class LivestockVisitController {

    private final LivestockVisitService visits;
    private final CertificateService certificates;
    private final FacilityAccess access;

    @Operation(summary = "담당 시설 도착 차량 목록 조회", description = "최신 도착순이며 canDecide는 판정 가능 여부, canApprove는 목적지와 사용 여부 및 유효시간을 확인한 승인 가능 여부입니다.")
    @GetMapping("/visits")
    public ApiResponse<Map<String, Object>> list(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(visits.list(access.resolve(jwt), page, size));
    }

    @Operation(summary = "도착 차량의 소독필증 상세 조회")
    @GetMapping("/certificates/{certificateId}")
    public ApiResponse<Map<String, Object>> certificate(@AuthenticationPrincipal Jwt jwt,
            @PathVariable long certificateId) {
        return ApiResponse.success(certificates.hubDetail(access.resolve(jwt).facilityId(), certificateId));
    }

    @Operation(summary = "도착 차량 진입 승인·거절", description = "담당 시설이 목적지인 미사용 유효 필증만 승인 시 사용 완료합니다. 거절할 때만 사유가 필요합니다. 같은 결정의 재요청은 기존 결과를 반환합니다.")
    @PatchMapping("/visits/{visitId}/entry-decision")
    public ApiResponse<Map<String, Object>> decide(@AuthenticationPrincipal Jwt jwt, @PathVariable long visitId,
            @Valid @RequestBody ArrivalDecision request) {
        return ApiResponse.success(visits.decide(access.resolve(jwt), visitId, request));
    }
}
