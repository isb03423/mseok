import { onUnmounted, ref } from 'vue';
import { recordDriverPosition } from '../api/driver.js';
import { showToast } from '../utils/feedback.js';

const TRACKING_KEY = 'mseok.driver.gps-plan';
const SEND_INTERVAL_MS = 5000;

export function useDriverGpsTracking() {
    const planId = ref(null);
    const status = ref('');
    let tracking = null;
    let disposed = false;
    let blockedPlanId = null;

    function release() {
        if (tracking) {
            if (tracking.watchId !== null) navigator.geolocation.clearWatch(tracking.watchId);
            tracking.controller.abort();
            tracking = null;
        }
        planId.value = null;
        status.value = '';
    }

    function stop(endedPlanId = null) {
        if (endedPlanId !== null && sessionStorage.getItem(TRACKING_KEY) !== String(endedPlanId)) return;
        release();
        blockedPlanId = null;
        sessionStorage.removeItem(TRACKING_KEY);
    }

    function start(vehicle) {
        if (disposed || !vehicle.running || !vehicle.planId || planId.value === vehicle.planId) return;
        stop();
        if (!navigator.geolocation) {
            blockedPlanId = vehicle.planId;
            showToast('위치 추적을 사용하려면 HTTPS 연결과 위치 서비스를 확인해 주세요.', 'warning');
            return;
        }

        // 한 브라우저의 위치는 현재 선택한 운행에만 연결합니다.
        const current = { watchId: null, controller: new AbortController(), lastSent: -Infinity, sending: false };
        tracking = current;
        planId.value = vehicle.planId;
        status.value = '위치 확인 중';
        sessionStorage.setItem(TRACKING_KEY, String(vehicle.planId));

        async function sendPosition(position) {
            if (tracking !== current || current.sending || position.timestamp - current.lastSent < SEND_INTERVAL_MS)
                return;
            current.sending = true;
            current.lastSent = position.timestamp;
            try {
                await recordDriverPosition(vehicle, position, current.controller.signal);
                if (tracking === current) status.value = '위치 추적 중';
            } catch (error) {
                if (tracking !== current) return;
                if ([401, 403, 404, 409].includes(error.response?.status)) {
                    stop();
                    blockedPlanId = vehicle.planId;
                    showToast('운행 또는 로그인 상태를 확인할 수 없어 위치 추적을 중지했습니다.', 'warning');
                } else {
                    status.value = '위치 전송 재시도 중';
                }
            } finally {
                current.sending = false;
            }
        }

        function handleLocationError(error) {
            if (tracking !== current) return;
            if (error.code === 1) {
                stop();
                blockedPlanId = vehicle.planId;
                showToast('브라우저 위치 권한이 거부되어 GPS 추적을 할 수 없습니다.', 'warning');
            } else {
                status.value = '위치 확인 중';
            }
        }

        try {
            current.watchId = navigator.geolocation.watchPosition(sendPosition, handleLocationError, {
                enableHighAccuracy: true,
                maximumAge: 0,
                timeout: 15000,
            });
        } catch {
            stop();
            blockedPlanId = vehicle.planId;
            showToast('브라우저 위치 서비스를 시작할 수 없습니다.', 'warning');
        }
    }

    function restore(vehicles) {
        const saved = sessionStorage.getItem(TRACKING_KEY);
        const active = vehicles.filter((item) => item.running && item.planId);
        // 현재 추적 중인 차량을 우선 유지하고, 운행 차량이 한 대일 때 자동으로 추적합니다.
        const vehicle = active.find((item) => String(item.planId) === saved)
            ?? (active.length === 1 && vehicles.every((item) => item.running !== null) ? active[0] : null);
        if (vehicle) {
            if (vehicle.planId !== blockedPlanId && vehicle.planId !== planId.value) {
                if (!saved) showToast('운행 중인 차량의 이동 경로를 기록하기 위해 GPS 추적을 시작합니다.');
                start(vehicle);
            }
        } else if (saved && vehicles.some((item) => item.running === null)) release();
        else stop();
    }

    // 새로고침에서는 운행 ID만 복원하고 실제 위치는 다시 브라우저에서 받습니다.
    onUnmounted(() => {
        disposed = true;
        release();
    });

    return { planId, status, start, stop, restore };
}
