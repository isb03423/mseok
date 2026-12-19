import { ElMessage, ElNotification } from 'element-plus';

// SSE 이벤트 알림과 같은 동작에서 발생한 중복 경고 토스트를 묶어 처리하는 시간 창(ms)입니다.
const SSE_TOAST_DEDUPE_MS = 1500;
const recentWarningToasts = new Set();
let lastEventNotificationAt = 0;

// 화면 본문과 분리된 공통 알림을 사용하고, 테마 변수는 앱의 최상위 요소에서 상속받습니다.
function feedbackTarget() {
    return document.querySelector('.app-theme') ?? document.body;
}

// 우측 상단에 이미 떠 있는 ElMessage 토스트가 있으면 그 아래로 ElNotification을 배치해 겹침을 막습니다.
function notificationOffset() {
    if (typeof document === 'undefined') return 16;
    let bottom = 0;
    for (const element of document.querySelectorAll('.el-message.is-right')) {
        const rect = element.getBoundingClientRect();
        if (rect.bottom > bottom) bottom = rect.bottom;
    }
    return bottom > 0 ? Math.ceil(bottom + 12) : 16;
}

export function showToast(message, type = 'success', { dedupeWithEvent = true } = {}) {
    const now = Date.now();
    const shouldDedupe = type === 'warning' && dedupeWithEvent;
    if (shouldDedupe && now - lastEventNotificationAt < SSE_TOAST_DEDUPE_MS) {
        return null;
    }

    const entry = { openedAt: now, handle: null };
    const handle = ElMessage({
        message,
        type,
        placement: 'top-right',
        duration: 4000,
        appendTo: feedbackTarget(),
        onClose: () => {
            recentWarningToasts.delete(entry);
        },
    });
    entry.handle = handle;
    if (shouldDedupe) {
        recentWarningToasts.add(entry);
    }
    return handle;
}

// 지속되는 연결 장애는 호출한 화면에서 복구되거나 화면을 닫을 때 알림을 해제합니다.
export function showConnectionWarning(title, message) {
    return ElNotification({
        title,
        message,
        type: 'warning',
        position: 'top-right',
        offset: notificationOffset(),
        duration: 0,
        appendTo: feedbackTarget(),
    });
}

// 실시간 관제 이벤트는 중요도에 따라 표시 시간을 달리하며 긴급 알림은 수동 확인까지 유지합니다(FE-06).
export function showEventNotification({ title, message, severity, onClick }) {
    const now = Date.now();
    lastEventNotificationAt = now;
    // 직전 같은 동작에서 먼저 뜬 경고 토스트가 있으면 닫아 SSE 알림 하나만 남깁니다.
    for (const entry of recentWarningToasts) {
        if (now - entry.openedAt < SSE_TOAST_DEDUPE_MS) {
            recentWarningToasts.delete(entry);
            entry.handle?.close?.();
        }
    }

    const normalized = String(severity ?? 'INFO').toUpperCase();
    const isCritical = normalized === 'CRITICAL' || normalized === 'URGENT';
    const type = isCritical ? 'error' : normalized === 'WARNING' ? 'warning' : 'info';
    const duration = isCritical ? 0 : normalized === 'WARNING' ? 6000 : 5000;
    return ElNotification({
        title,
        message,
        type,
        position: 'top-right',
        offset: notificationOffset(),
        duration,
        appendTo: feedbackTarget(),
        onClick,
    });
}
