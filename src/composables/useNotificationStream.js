import { onUnmounted, ref, watch } from 'vue';
import { getAccessToken } from '../api/client.js';
import { subscribeNotifications } from '../api/operations.js';
import { showEventNotification } from '../utils/feedback.js';

const MAX_HEADER_NOTIFICATIONS = 10;
const RESTART_DELAY_MS = 5000;

/**
 * 초기 알림 목록 조회가 끝난 뒤 SSE 스트림을 연결해 헤더 알림 목록과 미읽음 건수를 실시간 갱신한다.
 * changeCategory를 지정하면 해당 종류의 알림만 업무 목록에 전달하고, 연결 복구 신호는 항상 전달한다.
 * keepAlive는 스트림이 화면의 유일한 갱신 수단일 때 사용한다.
 * 목록 조회와 관계없이 연결하고, 인증 오류 뒤에도 로그인이 남아 있으면 다시 연결한다.
 */
export function useNotificationStream({
    enabled, notifications, onSelectAlert, account, onChange, changeCategory, keepAlive,
}) {
    let stream = null;
    let restartTimer;
    const connectionMessage = ref('');
    const seenIds = new Set();
    const sharedNotificationIds = new Set();

    function clearConnectionMessage() {
        connectionMessage.value = '';
    }

    function stop() {
        clearTimeout(restartTimer);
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
            onClick: () => onSelectAlert?.({ id, text: item.title ?? '', category: item.category, unread: !item.isRead }),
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

    function notifyChange(event, category) {
        if (event === 'resync' || (event === 'notification' && (!changeCategory || category === changeCategory))) {
            onChange?.();
        }
    }

    function handleEvent({ event, data }) {
        // 업무 목록 갱신은 헤더 알림의 중복 제거와 별개로 처리합니다.
        if (event !== 'notification') notifyChange(event);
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
            notifyChange(event, payload?.category);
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
            onOpen: () => {
                clearConnectionMessage();
                // 끊긴 동안 놓친 변경이 있을 수 있어 연결할 때마다 알립니다.
                onChange?.();
            },
            onEvent: handleEvent,
            onSharedOpen: () => {
                clearConnectionMessage();
                notifications.refresh();
                onChange?.();
            },
            onSharedEvent: ({ event, id, category }) => {
                notifyChange(event, category);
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
                // 다시 조회하면 화면이 만료된 로그인을 확인합니다.
                onChange?.();
                // start()는 토큰이 없으면 연결하지 않으므로 로그아웃된 화면은 다시 열지 않는다.
                if (keepAlive) restartTimer = setTimeout(start, RESTART_DELAY_MS);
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

    watch(
        () => Boolean(keepAlive) && enabled(),
        (ready) => {
            if (ready) start();
        },
        { immediate: true },
    );

    onUnmounted(stop);

    return { connectionMessage, stop };
}
