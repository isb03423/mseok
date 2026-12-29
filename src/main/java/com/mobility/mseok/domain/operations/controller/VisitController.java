
package com.mobility.mseok.domain.operations.controller;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.operations.dto.OperationRequests.Completion;
import com.mobility.mseok.domain.operations.dto.OperationRequests.EntryDecision;
import com.mobility.mseok.domain.operations.dto.OperationRequests.PlateCorrection;
import com.mobility.mseok.domain.operations.dto.OperationRequests.VisitCreate;
import com.mobility.mseok.domain.operations.service.CertificateService;
import com.mobility.mseok.domain.operations.service.VisitCommandService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "거점 차량 출입", description = "방문 번호판 정정, 미등록 차량 출입 판정과 소독 완료·필증 발급을 관리합니다.")
@RestController
@RequestMapping("/api/hub/visits")
@PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN')")
@RequiredArgsConstructor
public class VisitController {

    private final VisitCommandService visits;
    private final CertificateService certificates;
    private final FacilityAccess access;

    @Operation(summary = "차량 방문 등록 및 번호판 정정 (HUB-07)", description = "번호판 인식 기록의 차량번호를 정정하거나 번호판을 직접 입력해 방문을 등록합니다.")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Map<String, Object>> create(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody VisitCreate request) {
        return ApiResponse.success(visits.create(access.resolve(jwt), request));
    }

    @Operation(summary = "방문 번호판 정정 (HUB-08)", description = "소독필증 발급 전 방문 기록의 차량번호를 정정하고 등록 여부와 판정을 다시 계산합니다.")
    @PatchMapping("/{visitId}")
    public ApiResponse<Map<String, Object>> correctPlate(@AuthenticationPrincipal Jwt jwt, @PathVariable long visitId,
            @Valid @RequestBody PlateCorrection request) {
        return ApiResponse.success(visits.correctPlate(access.resolve(jwt), visitId, request));
    }

    @Operation(summary = "미등록 차량 출입 승인·거부", description = "방문 목적과 처리 사유를 기록하고 차단기 명령을 반환합니다.")
    @PatchMapping("/{visitId}/entry-decision")
    public ApiResponse<Map<String, Object>> decideEntry(@AuthenticationPrincipal Jwt jwt, @PathVariable long visitId,
            @Valid @RequestBody EntryDecision request) {
        return ApiResponse.success(visits.decideEntry(access.resolve(jwt), visitId, request));
    }

    @Operation(summary = "소독 완료 및 필증 발급 (HUB-10)", description = "필요 시 번호판 정정을 함께 반영해 소독 완료 이력과"
            + " 시설 주소와 선택한 소독지역을 기록합니다. 기타 선택 시 regionName은 필수입니다."
            + " destinationFacilityId를 생략하면 방문 시점의 운행 계획을 사용합니다."
            + " 운영 중인 축산관계시설을 지정하지 않으면 발급할 수 없습니다.")
    @PostMapping("/{visitId}/disinfection-completion")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Map<String, Object>> completion(@AuthenticationPrincipal Jwt jwt, @PathVariable long visitId,
            @Valid @RequestBody Completion request) {
        return ApiResponse.success(certificates.complete(access.resolve(jwt), visitId, request));
    }
}
