package com.mobility.mseok.domain.control.service;

import com.mobility.mseok.domain.control.dto.NotificationListResponse;
import com.mobility.mseok.domain.control.support.NotificationAudience;

/**
 * 새 알림이 저장된 뒤 트랜잭션 커밋 이후 SSE 구독자에게 전달하기 위한 내부 도메인 이벤트.
 */
public record NotificationCreatedEvent(Long facilityId, NotificationListResponse.Item item,
        NotificationAudience audience) {
    public NotificationCreatedEvent(Long facilityId, NotificationListResponse.Item item) {
        this(facilityId, item, NotificationAudience.ALL);
    }
}
