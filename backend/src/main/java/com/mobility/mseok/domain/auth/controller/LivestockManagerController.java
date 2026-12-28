package com.mobility.mseok.domain.auth.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.auth.dto.AdminHubChoiceResponse;
import com.mobility.mseok.domain.auth.dto.LivestockManagerListResponse;
import com.mobility.mseok.domain.auth.dto.LivestockManagerRequest;
import com.mobility.mseok.domain.auth.dto.LivestockManagerResponse;
import com.mobility.mseok.domain.auth.dto.LivestockManagerUpdateRequest;
import com.mobility.mseok.domain.auth.service.LivestockManagerService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "축산관계시설 관리자 관리")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/livestock-managers")
@PreAuthorize("hasRole('CONTROL_ADMIN')")
public class LivestockManagerController {

    private final LivestockManagerService managers;
    private final FacilityAccess facilityAccess;

    @Operation(summary = "축산관계시설 관리자 목록 조회")
    @GetMapping
    public ApiResponse<LivestockManagerListResponse> list(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        facilityAccess.resolve(jwt);
        return ApiResponse.success(managers.list(page, size));
    }

    @Operation(summary = "담당 축산관계시설 선택 목록")
    @GetMapping("/facilities")
    public ApiResponse<List<AdminHubChoiceResponse>> facilities(@AuthenticationPrincipal Jwt jwt) {
        facilityAccess.resolve(jwt);
        return ApiResponse.success(managers.facilities());
    }

    @Operation(summary = "축산관계시설 관리자 사전 등록")
    @PostMapping
    public ResponseEntity<ApiResponse<LivestockManagerResponse>> create(@AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody LivestockManagerRequest request) {
        facilityAccess.resolve(jwt);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(managers.create(request)));
    }

    @Operation(summary = "축산관계시설 관리자 담당 시설·사용 여부 변경")
    @PatchMapping("/{userId}")
    public ApiResponse<LivestockManagerResponse> update(@AuthenticationPrincipal Jwt jwt, @PathVariable long userId,
            @RequestBody LivestockManagerUpdateRequest request) {
        facilityAccess.resolve(jwt);
        return ApiResponse.success(managers.update(userId, request));
    }
}
