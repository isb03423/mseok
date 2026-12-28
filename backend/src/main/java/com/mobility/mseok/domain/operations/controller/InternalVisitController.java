
package com.mobility.mseok.domain.operations.controller;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.operations.dto.OperationRequests.GateResult;
import com.mobility.mseok.domain.operations.dto.OperationRequests.PlateEvent;
import com.mobility.mseok.domain.operations.service.VisitCommandService;
import com.mobility.mseok.global.response.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "현장 연계 · 차량 출입", description = "현장 장비가 번호판 인식 이벤트와 차단기 결과를 전송합니다. X-Service-Key 헤더로 인증합니다.")
@RestController
@RequestMapping("/internal/plate-events")
@RequiredArgsConstructor
public class InternalVisitController {

    private final VisitCommandService visits;

    @Operation(summary = "번호판 인식 이벤트 수신 (INT-01)", description = "인식 이벤트를 저장하고 방역 판정과 차단기 명령을 반환합니다."
            + " 거점소독시설에서 인식에 실패하면 entryId와 판정은 null이며 차단기 명령은 HOLD입니다.")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Map<String, Object>> ingest(@Valid @RequestBody PlateEvent request) {
        return ApiResponse.success(visits.ingest(request));
    }

    @Operation(summary = "차단기 동작 결과 수신 (INT-02)", description = "연결된 출입 기록에 실제 진입 결과를 저장하고 명령과 동작 결과가 다른지 반환합니다."
            + " 축산관계시설의 진입 결과는 시설 관리자의 결정으로만 기록하므로 409를 반환합니다.")
    @PostMapping("/{eventId}/gate-results")
    public ApiResponse<Map<String, Object>> gateResult(@PathVariable long eventId,
            @Valid @RequestBody GateResult request) {
        return ApiResponse.success(visits.recordGate(eventId, request));
    }
}
