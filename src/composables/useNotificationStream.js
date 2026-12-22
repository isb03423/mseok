import { onUnmounted, ref, watch } from 'vue';
import { getAccessToken } from '../api/client.js';
import { subscribeNotifications } from '../api/operations.js';
import { showEventNotification } from '../utils/feedback.js';

const MAX_HEADER_NOTIFICATIONS = 10;

/**
 * 초기 알림 목록 조회가 끝난 뒤 SSE 스트림을 연결해 헤더 알림 목록과 미읽음 건수를 실시간 갱신한다.
 */
export function useNotificationStream({ enabled, notifications, onSelectAlert, account }) {
    let stream = null;
    const connectionMessage = ref('');
    const seenIds = new Set();
    const sharedNotificationIds = new Set();

    function clearConnectionMessage() {
        connectionMessage.value = '';
    }

    function stop() {
        stream?.close();
        stream = null;
        sharedNotificationIds.clear();
        clearConnectionMessage();
    }

    function notifyItem(item) {
        const id = Number(item.notificationId);
        showEventNotification({
            title: item.title || '새 알림',
            message: item.message || '',
            severity: item.severity,
            onClick: () => onSelectAlert?.({ id, text: item.title ?? '', unread: !item.isRead }),
        });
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

        notifyItem(item);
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
            clearConnectionMessage();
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
        connectionMessage.value = '실시간 알림 연결 중입니다.';
        stream = subscribeNotifications({
            initialLastEventId: String(initialLastEventId ?? ''),
            onOpen: clearConnectionMessage,
            onEvent: handleEvent,
            onSharedOpen: () => {
                clearConnectionMessage();
                notifications.refresh();
            },
            onSharedEvent: ({ event, id }) => {
                if (event === 'notification') {
                    const notificationId = Number(id);
                    if (!Number.isSafeInteger(notificationId) || notificationId < 1 || seenIds.has(notificationId)) return;
                    sharedNotificationIds.add(notificationId);
                } else if (event !== 'resync') return;
                notifications.refresh();
            },
            onError: () => {
                // 짧은 네트워크 단절은 자동 재연결하므로 별도 팝업을 반복해서 띄우지 않습니다.
                connectionMessage.value = '실시간 알림을 다시 연결하고 있습니다.';
            },
            onAuthError: () => {
                stream = null;
                connectionMessage.value = '실시간 알림을 받으려면 다시 로그인해 주세요.';
            },
        }, account);
    }

    watch(
        () => (enabled() ? notifications.data.value : null),
        (data) => {
            if (!data) return;
            for (const item of data.items ?? []) {
                if (item?.notificationId == null) continue;
                const id = Number(item.notificationId);
                if (sharedNotificationIds.delete(id) && !seenIds.has(id)) notifyItem(item);
                seenIds.add(id);
            }
            // 조회 목록에 들어오지 않은 오래된 신호는 다시 저장하지 않습니다.
            for (const id of sharedNotificationIds) {
                if (id <= data.latestNotificationId) sharedNotificationIds.delete(id);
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

    return { connectionMessage, stop };
}
