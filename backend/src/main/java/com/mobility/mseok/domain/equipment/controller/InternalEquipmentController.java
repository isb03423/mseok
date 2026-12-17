
package com.mobility.mseok.domain.equipment.controller;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.equipment.dto.EquipmentRequests.Telemetry;
import com.mobility.mseok.domain.equipment.service.EquipmentService;
import com.mobility.mseok.global.response.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "현장 연계 · 설비 계측", description = "현장 장비가 설비 계측값을 전송합니다. X-Service-Key 헤더로 인증합니다.")
@RestController
@RequestMapping("/internal/equipments")
@RequiredArgsConstructor
public class InternalEquipmentController {

    private final EquipmentService equipment;

    @Operation(summary = "설비 계측값 수신 (INT-07)", description = "온도, 압력, 약품 잔량과 유량 등을 저장하고 설비 알림 생성 여부를 반환합니다.")
    @PostMapping("/{equipmentId}/telemetry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<Map<String, Object>> ingest(@PathVariable long equipmentId,
            @Valid @RequestBody Telemetry request) {
        return ApiResponse.success(equipment.ingest(equipmentId, request));
    }
}
