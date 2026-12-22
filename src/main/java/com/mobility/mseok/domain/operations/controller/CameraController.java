
package com.mobility.mseok.domain.operations.controller;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.mobility.mseok.domain.operations.dto.OperationRequests.PlateEvent;
import com.mobility.mseok.domain.operations.dto.OperationRequests.RecognitionResult;
import com.mobility.mseok.domain.operations.service.FieldServiceClient;
import com.mobility.mseok.domain.operations.service.FieldServiceClient.CameraRecognition;
import com.mobility.mseok.domain.operations.service.RecognitionQueryService;
import com.mobility.mseok.domain.operations.service.VisitCommandService;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;
import com.mobility.mseok.global.security.FacilityAccess.Scope;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;

@Tag(name = "거점 카메라", description = "거점 카메라 목록을 조회하고 실시간 영상 재생 세션을 요청합니다.")
@RestController
@RequestMapping("/api/hub")
@PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN')")
@RequiredArgsConstructor
public class CameraController {

    private final FieldServiceClient field;
    private final FacilityAccess access;
    private final VisitCommandService visits;
    private final RecognitionQueryService recognitions;
    private final Validator validator;

    @Operation(summary = "거점 카메라 목록 조회 (HUB-02)", description = "시설에 등록된 카메라와 영상 스트림 정보를 조회합니다.")
    @GetMapping("/camera-streams")
    public ApiResponse<Map<String, Object>> streams(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Long facilityId) {
        Long facility = access.resolve(jwt).restrict(facilityId);
        if (facility == null || facility <= 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "조회할 시설을 선택해 주세요.");
        }
        List<Map<String, Object>> cameras = field.cameraCatalog(facility).stream().map(CameraController::stream)
                .toList();
        return ApiResponse.success(Map.of("cameras", cameras));
    }

    @Operation(summary = "카메라 영상 재생 세션 생성 (HUB-03)", description = "조회 권한이 있는 카메라의 실시간 영상 재생 URL을 요청합니다.")
    @PostMapping("/cameras/{cameraId}/live-sessions")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Map<String, Object>> start(@AuthenticationPrincipal Jwt jwt, @PathVariable long cameraId,
            @RequestParam(defaultValue = "MJPEG") String protocol) {
        if (!"MJPEG".equals(protocol)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "지원하지 않는 카메라 재생 형식입니다.");
        }
        Scope scope = access.resolve(jwt);
        if (scope.facilityId() != null) {
            field.cameraCode(scope.facilityId(), cameraId);
        }
        return ApiResponse.success(field.session(cameraId, scope.userId()));
    }

    @Operation(summary = "카메라 번호판 인식", description = "수동 요청 또는 초음파 감지 ID에 해당하는 영상의 번호판을 읽고 결과를 반환합니다.")
    @PostMapping("/cameras/{cameraId}/plate-recognitions")
    public ApiResponse<Map<String, Object>> recognize(@AuthenticationPrincipal Jwt jwt, @PathVariable long cameraId,
            @RequestParam(required = false) Long facilityId, @RequestParam(required = false) String triggerId) {
        Long facility = access.resolve(jwt).restrict(facilityId);
        if (facility == null || facility <= 0 || cameraId <= 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "인식할 시설과 카메라를 선택해 주세요.");
        }
        if (triggerId != null && !triggerId.matches("[0-9a-f]{32}")) {
            throw new BusinessException(ErrorCode.INVALID_INPUT, "초음파 감지 ID가 올바르지 않습니다.");
        }
        String cameraCode = field.cameraCode(facility, cameraId);
        CameraRecognition capture = triggerId == null
                ? field.recognizeCamera(cameraId)
                : field.recognizeCamera(cameraId, triggerId);
        if ("NO_FRAME".equals(capture.status()) || "BUSY".equals(capture.status())
                || "TRIGGER_EXPIRED".equals(capture.status())) {
            return ApiResponse.success(Map.of("recognitionStatus", capture.status()));
        }
        RecognitionResult result = switch (capture.status()) {
            case "SUCCESS" -> RecognitionResult.SUCCESS;
            case "LOW_CONFIDENCE" -> RecognitionResult.LOW_CONFIDENCE;
            case "FAIL" -> RecognitionResult.FAIL;
            case null, default -> throw new BusinessException(ErrorCode.FIELD_SERVICE_UNAVAILABLE);
        };
        // 수동 요청과 초음파 감지 요청 모두 동일한 판정 및 이벤트 중복 방지 규칙을 사용합니다.
        PlateEvent event = new PlateEvent(facility, cameraCode, capture.detectedAt(), result, capture.plateNumber(),
                capture.detectionConfidence(), capture.ocrConfidence(), null, capture.eventKey());
        if (!validator.validate(event).isEmpty()) {
            throw new BusinessException(ErrorCode.FIELD_SERVICE_UNAVAILABLE);
        }
        Number id = (Number) visits.ingest(event).get("eventId");
        return ApiResponse.success(recognitions.event(facility, id.longValue()));
    }

    private static Map<String, Object> stream(Map<?, ?> camera) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("cameraId", camera.get("cameraId"));
        item.put("cameraName", camera.containsKey("cameraName") ? camera.get("cameraName") : camera.get("name"));
        item.put("status", camera.get("status"));
        item.put("streamType", camera.get("streamType"));
        item.put("streamUrl", camera.get("streamUrl"));
        return item;
    }
}
