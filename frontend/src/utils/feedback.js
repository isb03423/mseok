import { ElNotification } from 'element-plus';

const TOAST_TITLES = {
    success: '작업 완료',
    info: '안내',
    warning: '주의',
    error: '오류',
};

// SSE 이벤트 알림과 같은 동작에서 발생한 중복 경고 토스트를 묶어 처리하는 시간 창(ms)입니다.
const SSE_TOAST_DEDUPE_MS = 1500;
const recentWarningToasts = new Set();
let lastEventNotificationAt = 0;

// 관리자 화면에서는 현재 헤더의 실제 하단에서 여백을 두고 모든 안내를 시작합니다.
function headerFeedbackOffset() {
    if (typeof document === 'undefined') return 16;
    const headerBottom = document.querySelector('.ops-header')?.getBoundingClientRect().bottom ?? 0;
    return Math.max(16, Math.ceil(headerBottom + 12));
}

// 작업 토스트와 실시간 알림을 같은 목록에 추가해 발생한 순서대로 세로 배치합니다.
function feedbackTarget() {
    const root = document.querySelector('.app-theme') ?? document.body;
    let stack = root.querySelector(':scope > .feedback-stack');
    if (!stack) {
        stack = document.createElement('div');
        stack.className = 'feedback-stack';
        root.append(stack);
    }
    stack.style.setProperty('--feedback-top', `${headerFeedbackOffset()}px`);
    return stack;
}

export function showToast(message, type = 'success', { dedupeWithEvent = true } = {}) {
    const now = Date.now();
    const shouldDedupe = type === 'warning' && dedupeWithEvent;
    if (shouldDedupe && now - lastEventNotificationAt < SSE_TOAST_DEDUPE_MS) {
        return null;
    }

    const entry = { openedAt: now, handle: null };
    // 작업 결과도 실시간 알림과 같은 카드에 상태 제목과 메시지를 표시합니다.
    const handle = ElNotification({
        title: TOAST_TITLES[type],
        message,
        type,
        customClass: 'feedback-toast',
        position: 'top-right',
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
        duration,
        appendTo: feedbackTarget(),
        onClick,
    });
}
