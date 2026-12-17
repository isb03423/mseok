import { ElMessage, ElNotification } from 'element-plus';

// 화면 본문과 분리된 공통 알림을 사용하고, 테마 변수는 앱의 최상위 요소에서 상속받습니다.
function feedbackTarget() {
    return document.querySelector('.app-theme') ?? document.body;
}

export function showToast(message, type = 'success') {
    ElMessage({ message, type, placement: 'top-right', duration: 4000, appendTo: feedbackTarget() });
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
