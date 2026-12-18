package com.mobility.mseok.domain.control.dto;

import java.time.OffsetDateTime;
import java.util.List;

import com.mobility.mseok.global.response.PageInfo;

/**
 * 알림 목록 및 미읽음 건수 응답(COM-04).
 */
public record NotificationListResponse(
        long unreadCount,
        long latestNotificationId,
        List<Item> items,
        PageInfo pageInfo) {

    public record Item(
            long notificationId,
            String category,
            String severity,
            String title,
            String message,
            String targetType,
            Long targetId,
            boolean isRead,
            OffsetDateTime createdAt) {
    }
}
