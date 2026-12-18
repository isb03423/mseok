package com.mobility.mseok.domain.control.service;

import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.mobility.mseok.domain.control.dto.NotificationListResponse;
import com.mobility.mseok.domain.control.repository.NotificationRepository;
import com.mobility.mseok.domain.control.support.ControlClock;
import com.mobility.mseok.domain.control.support.ControlSupport;
import com.mobility.mseok.global.exception.BusinessException;
import com.mobility.mseok.global.exception.ErrorCode;
import com.mobility.mseok.global.response.PageInfo;
import com.mobility.mseok.global.security.FacilityAccess;

import lombok.RequiredArgsConstructor;

/**
 * 알림 조회 및 사용자별 읽음 처리 서비스(COM-04, COM-05).
 */
@Service
@RequiredArgsConstructor
public class NotificationService {

    public static final Set<String> CATEGORIES = Set.of(
            "ALL", "VIOLATION", "FACILITY", "GPS", "EQUIPMENT", "REPORT");

    private final NotificationRepository notificationRepository;
    private final ControlClock clock;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public NotificationListResponse getNotifications(FacilityAccess.Scope scope, String category,
            Boolean unreadOnly, int page, int size) {
        long offset = PageInfo.offset(page, size);
        String resolvedCategory = ControlSupport.validateOptionalEnum(category, CATEGORIES, "category");
        if (resolvedCategory == null) {
            resolvedCategory = "ALL";
        }
        boolean onlyUnread = Boolean.TRUE.equals(unreadOnly);

        long unreadCount = notificationRepository.countUnreadInScope(scope.userId(), scope.facilityId());
        // 발생 시각순 목록과 동일한 스냅샷에서 권한 범위 전체의 SSE 연결 기준 ID를 조회한다.
        long latestNotificationId = notificationRepository.findLatestNotificationId(scope.facilityId());
        long total = notificationRepository.countNotifications(
                scope.userId(), scope.facilityId(), resolvedCategory, onlyUnread);
        List<NotificationListResponse.Item> items = total == 0
                ? List.of()
                : notificationRepository.findNotifications(
                        scope.userId(), scope.facilityId(), resolvedCategory, onlyUnread, offset, size);
        return new NotificationListResponse(unreadCount, latestNotificationId, items, PageInfo.of(page, size, total));
    }

    @Transactional
    public void markAsRead(FacilityAccess.Scope scope, long notificationId) {
        NotificationRepository.NotificationTarget target = notificationRepository.findNotificationTarget(notificationId)
                .orElseThrow(() -> ControlSupport.notFound("알림을 찾을 수 없습니다."));
        if (scope.facilityId() != null) {
            if (target.facilityId() == null || !scope.facilityId().equals(target.facilityId())) {
                throw new BusinessException(ErrorCode.ACCESS_DENIED);
            }
        }
        notificationRepository.markAsReadIdempotent(notificationId, scope.userId(), clock.now());
    }

    @Transactional
    public void markAllAsRead(FacilityAccess.Scope scope) {
        notificationRepository.markAllAsReadInScope(scope.userId(), scope.facilityId(), clock.now());
    }
}
