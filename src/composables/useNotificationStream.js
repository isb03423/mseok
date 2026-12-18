import { onUnmounted, watch } from 'vue';
import { getAccessToken } from '../api/client.js';
import { subscribeNotifications } from '../api/operations.js';
import { showConnectionWarning, showEventNotification } from '../utils/feedback.js';

const MAX_HEADER_NOTIFICATIONS = 10;

/**
 * 초기 알림 목록 조회가 끝난 뒤 SSE 스트림을 연결해 헤더 알림 목록과 미읽음 건수를 실시간 갱신한다.
 */
export function useNotificationStream({ enabled, notifications, onSelectAlert }) {
    let stream = null;
    let connectionWarning = null;
    const seenIds = new Set();

    function clearWarning() {
        connectionWarning?.close?.();
        connectionWarning = null;
    }

    function stop() {
        stream?.close();
        stream = null;
        clearWarning();
    }

    function handleIncomingNotification(item) {
        if (!item || item.notificationId == null) return;
        const id = Number(item.notificationId);
        if (seenIds.has(id)) return;
        seenIds.add(id);

        const current = notifications.data.value;
        const existingItems = current?.items ?? [];
        if (existingItems.some((entry) => Number(entry.notificationId) === id)) return;

        const nextItems = [item, ...existingItems].slice(0, MAX_HEADER_NOTIFICATIONS);
        const nextUnreadCount = (current?.unreadCount ?? 0) + (item.isRead ? 0 : 1);
        notifications.data.value = {
            ...current,
            latestNotificationId: Math.max(current?.latestNotificationId ?? 0, id),
            unreadCount: nextUnreadCount,
            items: nextItems,
        };

        showEventNotification({
            title: item.title || '새 알림',
            message: item.message || '',
            severity: item.severity,
            onClick: () => onSelectAlert?.({ id, text: item.title ?? '', unread: !item.isRead }),
        });
    }

    function handleEvent({ event, data }) {
        if (!data) return;
        let payload;
        try {
            payload = JSON.parse(data);
        } catch {
            return;
        }

        if (event === 'connected') {
            clearWarning();
            const current = notifications.data.value;
            if (current && typeof payload.unreadCount === 'number' && current.unreadCount !== payload.unreadCount) {
                notifications.data.value = { ...current, unreadCount: payload.unreadCount };
            }
            return;
        }

        if (event === 'notification') {
            handleIncomingNotification(payload);
            return;
        }

        if (event === 'resync') {
            notifications.retry();
        }
    }

    function start(initialLastEventId) {
        if (stream || !getAccessToken()) return;
        stream = subscribeNotifications({
            initialLastEventId: String(initialLastEventId ?? ''),
            onOpen: clearWarning,
            onEvent: handleEvent,
            onError: () => {
                if (!connectionWarning) {
                    connectionWarning = showConnectionWarning(
                        '실시간 알림 연결',
                        '실시간 알림 연결이 끊어졌습니다. 자동으로 다시 연결합니다.',
                    );
                }
            },
            onAuthError: () => {
                stream = null;
                clearWarning();
            },
        });
    }

    watch(
        () => (enabled() ? notifications.data.value : null),
        (data) => {
            if (!data) return;
            for (const item of data.items ?? []) {
                if (item?.notificationId != null) seenIds.add(Number(item.notificationId));
            }
            // 시각순으로 조회한 일부 목록의 ID는 과거 알림 재전송을 유발할 수 있다.
            const latestId = data.latestNotificationId;
            if (!stream) {
                start(latestId);
            } else if (latestId != null) {
                stream.setLastEventId(latestId);
            }
        },
        { immediate: true },
    );

    onUnmounted(stop);

    return { stop };
}
