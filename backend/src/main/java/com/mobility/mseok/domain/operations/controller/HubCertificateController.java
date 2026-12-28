
package com.mobility.mseok.domain.operations.controller;

import java.util.List;
import java.util.Map;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.operations.dto.OperationRequests.Reprint;
import com.mobility.mseok.domain.operations.service.CertificateService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "거점 소독필증 관리", description = "담당 시설의 소독필증을 조회하고 재출력합니다.")
@RestController
@RequestMapping("/api/hub/disinfection-certificates")
@PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN')")
@RequiredArgsConstructor
public class HubCertificateController {

    private final CertificateService certificates;
    private final FacilityAccess access;

    @Operation(summary = "소독필증 도착지 선택 목록", description = "운영 중인 축산관계시설의 ID와 명칭, 지역, 주소를 조회합니다.")
    @GetMapping("/destinations")
    public ApiResponse<List<Map<String, Object>>> destinations() {
        return ApiResponse.success(certificates.destinations());
    }

    @Operation(summary = "거점 소독필증 상세 조회 (HUB-13)", description = "차량번호, 소독지역, 소독 시각, 유효기간과 QR 코드에 사용할 값을 조회합니다.")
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
}
