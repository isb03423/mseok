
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
import com.mobility.mseok.domain.operations.dto.OperationRequests.VisitCreate;
import com.mobility.mseok.domain.operations.dto.OperationRequests.VisitUpdate;
import com.mobility.mseok.domain.operations.service.CertificateService;
import com.mobility.mseok.domain.operations.service.VisitCommandService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "거점 차량 출입", description = "차량 방문 기록과 소독 완료 처리를 관리합니다.")
@RestController
@RequestMapping("/api/hub/visits")
@PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN')")
@RequiredArgsConstructor
public class VisitController {

    private final VisitCommandService visits;
    private final CertificateService certificates;
    private final FacilityAccess access;

    @Operation(summary = "차량 방문 등록 (HUB-07)", description = "번호판 인식 기록을 연결하거나 번호판을 직접 입력해 방문과 소독 초안을 등록합니다.")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Map<String, Object>> create(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody VisitCreate request) {
        return ApiResponse.success(visits.create(access.resolve(jwt), request));
    }

    @Operation(summary = "차량 방문 수정 (HUB-08)", description = "소독필증 발급 전 방문 초안을 수정합니다.")
    @PatchMapping("/{visitId}")
    public ApiResponse<Map<String, Object>> update(@AuthenticationPrincipal Jwt jwt, @PathVariable long visitId,
            @Valid @RequestBody VisitUpdate request) {
        return ApiResponse.success(visits.update(access.resolve(jwt), visitId, request));
    }

    @Operation(summary = "차량 진입 판단 조회 (HUB-09)", description = "방역 판정 결과와 차단기 명령, 적용한 판정 기준을 조회합니다.")
    @PostMapping("/{visitId}/entry-decisions")
    public ApiResponse<Map<String, Object>> decision(@AuthenticationPrincipal Jwt jwt, @PathVariable long visitId) {
        return ApiResponse.success(visits.decision(access.resolve(jwt), visitId));
    }

    @Operation(summary = "소독 완료 및 필증 발급 (HUB-10)", description = "방문 건의 소독 완료 이력을 저장하고 유효기간이 포함된 소독필증을 발급합니다.")
    @PostMapping("/{visitId}/disinfection-completion")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Map<String, Object>> completion(@AuthenticationPrincipal Jwt jwt, @PathVariable long visitId,
            @Valid @RequestBody Completion request) {
        return ApiResponse.success(certificates.complete(access.resolve(jwt), visitId, request));
    }
}
