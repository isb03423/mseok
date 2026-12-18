package com.mobility.mseok.domain.control.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.control.dto.GpsTrackIngestRequest;
import com.mobility.mseok.domain.control.dto.GpsTrackIngestResponse;
import com.mobility.mseok.domain.control.service.GpsTrackIngestService;
import com.mobility.mseok.global.response.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "현장 연계 · GPS 위치 수집", description = "GPS 측정 기록을 전송합니다. X-GPS-API-Key 헤더로 인증합니다.")
@RestController
@RequestMapping("/internal/gps-tracks")
@RequiredArgsConstructor
public class InternalGpsController {

    private final GpsTrackIngestService gpsTracks;

    @Operation(summary = "차량 GPS 측정 기록 수신", description = "차량 ID, WGS84 좌표, 측정 시각, 속도를 저장합니다.")
    @SecurityRequirement(name = "gpsApiKey")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<GpsTrackIngestResponse> ingest(@Valid @RequestBody GpsTrackIngestRequest request) {
        return ApiResponse.success(gpsTracks.ingest(request));
    }
}
