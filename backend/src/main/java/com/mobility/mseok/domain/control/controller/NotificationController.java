package com.mobility.mseok.domain.control.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.mobility.mseok.domain.control.dto.NotificationListResponse;
import com.mobility.mseok.domain.control.service.NotificationService;
import com.mobility.mseok.domain.control.service.NotificationSseService;
import com.mobility.mseok.global.response.ApiResponse;
import com.mobility.mseok.global.security.FacilityAccess;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "알림", description = "알림 조회 및 읽음 처리(COM-04, COM-05)")
@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final FacilityAccess facilityAccess;
    private final NotificationService notificationService;
    private final NotificationSseService notificationSseService;

    @Operation(summary = "알림 실시간 스트림 구독(SSE)", description = "권한 범위 내 신규 알림을 실시간 전송하며 Last-Event-ID로 누락 알림을 복구합니다.")
    @PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN', 'LIVESTOCK_ADMIN')")
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> streamNotifications(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId) {
        FacilityAccess.Scope scope = facilityAccess.resolve(jwt);
        SseEmitter emitter = notificationSseService.subscribe(scope, lastEventId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().noTransform())
                .header("X-Accel-Buffering", "no")
                .body(emitter);
    }

    @Operation(summary = "알림 목록 및 미읽음 건수 조회(COM-04)")
    @PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN', 'LIVESTOCK_ADMIN')")
    @GetMapping
    public ApiResponse<NotificationListResponse> getNotifications(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "ALL") String category,
            @RequestParam(required = false) Boolean unreadOnly,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        FacilityAccess.Scope scope = facilityAccess.resolve(jwt);
        return ApiResponse.success(notificationService.getNotifications(scope, category, unreadOnly, page, size));
    }

    @Operation(summary = "알림 단건 읽음 처리(COM-05)")
    @PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN', 'LIVESTOCK_ADMIN')")
    @PatchMapping("/{notificationId}/read")
    public ResponseEntity<Void> markAsRead(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable long notificationId) {
        FacilityAccess.Scope scope = facilityAccess.resolve(jwt);
        notificationService.markAsRead(scope, notificationId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "수신 범위 알림 일괄 읽음 처리(COM-05 확장)")
    @PreAuthorize("hasAnyRole('HUB_ADMIN', 'CONTROL_ADMIN', 'LIVESTOCK_ADMIN')")
    @PatchMapping("/read-all")
    public ResponseEntity<Void> markAllAsRead(@AuthenticationPrincipal Jwt jwt) {
        FacilityAccess.Scope scope = facilityAccess.resolve(jwt);
        notificationService.markAllAsRead(scope);
        return ResponseEntity.noContent().build();
    }
}
