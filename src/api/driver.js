import {
    getData, postData, datePart, displayDateTime, displayDisinfectionRegion, vehicleStatusLabels, vehicleTypes,
} from './operations.js';
import { api } from './client.js';
import { openSseStream } from './sse.js';

export async function loadDriverPlans(signal) {
    const plans = await getData('/me/travel-plans', {}, signal);
    if (!Array.isArray(plans)) throw new Error('Invalid travel plans response');
    return plans;
}

export const subscribeDriverPlans = (options) => openSseStream('/me/travel-plans/stream', options);

export function applyDriverPlans(vehicles, plans) {
    return vehicles.map((vehicle) => {
        const active = plans?.find((plan) => plan.vehicleId === vehicle.id);
        return {
            ...vehicle,
            running: plans === null ? null : Boolean(active),
            planId: active?.planId ?? null,
            startedAt: active?.startedAt ?? null,
            // 발급 시 채워진 경로와 처음 자동으로 시작한 경위를 함께 표시합니다.
            startedWithoutRoute: active?.startedWithoutRoute === true,
            routeFrom: active?.routeFrom ?? null,
            routeTo: active?.routeTo ?? null,
            canSelectDestination: active?.status === 'ARRIVED' && active.canSelectDestination === true,
            operationEnabled: plans !== null && (Boolean(active) || vehicle.status === '등록'),
        };
    });
}

export async function loadDriverVehicles() {
    const { vehicles } = await getData('/me/vehicles');
    if (!vehicles.length) return [];
    // 운행 목록 조회에 실패해도 차량과 소독필증은 열 수 있게 합니다.
    const plans = await loadDriverPlans().catch(() => null);
    return applyDriverPlans(vehicles.map((vehicle) => ({
        id: vehicle.vehicleId,
        plate: vehicle.plateNumber,
        type: vehicleTypes[vehicle.vehicleType] ?? vehicle.vehicleType,
        status: vehicleStatusLabels[vehicle.status] ?? '—',
    })), plans);
}

export async function loadTravelFacilities(signal) {
    const facilities = await getData('/me/travel-facilities', {}, signal);
    if (!Array.isArray(facilities?.origins) || !Array.isArray(facilities.destinations)) {
        throw new Error('Invalid travel facilities response');
    }
    return facilities;
}

// 다음 도착지는 기존 운행 ID를 지정해 요청하므로 오래된 확인창에서 새 운행을 덮어쓸 수 없습니다.
export async function startNextDriverPlan(vehicle, destinationFacilityId) {
    const plan = await postData(`/me/vehicles/${vehicle.id}/travel-plan/${vehicle.planId}/next`, { destinationFacilityId });
    if (plan?.status !== 'DRIVING' || plan.planId === vehicle.planId) throw new Error('Invalid next travel plan');
    return updatedDriverVehicle(vehicle, plan);
}

export async function setDriverRunning(vehicle, running, route) {
    const path = `/me/vehicles/${vehicle.id}/travel-plan`;
    const plan = running ? await postData(path, route) : await postData(`${path}/${vehicle.planId}/finish`);
    return updatedDriverVehicle(vehicle, plan);
}

function updatedDriverVehicle(vehicle, plan) {
    if (!plan?.planId || plan.vehicleId !== vehicle.id || !['DRIVING', 'ARRIVED', 'ENDED'].includes(plan.status)) {
        throw new Error('Invalid travel plan response');
    }
    return applyDriverPlans([vehicle], plan.status === 'ENDED' ? [] : [plan])[0];
}

export async function recordDriverPosition(vehicle, position, signal) {
    const { latitude, longitude, speed } = position.coords;
    const response = await api.post(
        `/me/travel-plans/${vehicle.planId}/gps-tracks`,
        {
            vehicleId: vehicle.id,
            latitude,
            longitude,
            recordedAt: new Date(position.timestamp).toISOString(),
            speedKmh: Number.isFinite(speed) && speed >= 0 ? speed * 3.6 : null,
        },
        { signal },
    );
    if (response?.code !== 'SUCCESS') throw new Error('Invalid GPS response');
}

// 목록과 상세에 공통으로 오는 값만 변환합니다. 이름과 연락처는 상세 응답의 마스킹을 유지합니다.
function certificateView(item) {
    return {
        id: item.certificateId,
        number: item.certificateNo,
        plate: item.plateNumber,
        type: vehicleTypes[item.vehicleType] ?? item.vehicleType,
        site: item.facilityName,
        disinfectionRegion: displayDisinfectionRegion(item),
        name: item.maskedDriverName,
        phone: item.maskedDriverPhone,
        route: [item.routeFrom, item.routeTo].filter(Boolean).join(' → '),
        treatment: item.disinfectionNote,
        date: displayDateTime(item.completedAt),
        month: datePart(item.completedAt).slice(0, 7),
        status: ({ VALID: '유효', USED: '사용 완료' })[item.status] ?? '만료',
    };
}

export async function loadDriverCertificates(params, signal) {
    const result = await getData('/me/disinfection-certificates', params, signal);
    return { ...result, items: result.items.map(certificateView) };
}

export async function loadDriverCertificate(id, signal) {
    return certificateView(await getData('/me/disinfection-certificates/' + id, {}, signal));
}
