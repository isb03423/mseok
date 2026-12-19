import { getData, postData, datePart, vehicleTypes } from './operations.js';

export async function loadDriverVehicles() {
    const { vehicles } = await getData('/me/vehicles');
    return vehicles.map((vehicle) => ({
        id: vehicle.vehicleId,
        plate: vehicle.plateNumber,
        type: vehicleTypes[vehicle.vehicleType] ?? vehicle.vehicleType,
        status: { ACTIVE: '등록', SUSPENDED: '정지', CANCELLED: '등록 취소' }[vehicle.status] ?? '—',
    }));
}

// 목록과 상세에 공통으로 오는 값만 변환합니다. 이름과 연락처는 상세 응답의 마스킹을 유지합니다.
function certificateView(item) {
    return {
        id: item.certificateId,
        number: item.certificateNo,
        plate: item.plateNumber,
        type: vehicleTypes[item.vehicleType] ?? item.vehicleType,
        site: item.facilityName,
        city: item.region,
        name: item.maskedDriverName,
        phone: item.maskedDriverPhone,
        route: [item.routeFrom, item.routeTo].filter(Boolean).join(' → '),
        treatment: item.disinfectionNote,
        date: datePart(item.completedAt),
        month: datePart(item.completedAt).slice(0, 7),
        status: item.status === 'VALID' ? '유효' : '만료',
    };
}

export async function loadDriverCertificates(params, signal) {
    const result = await getData('/me/disinfection-certificates', params, signal);
    return { ...result, items: result.items.map(certificateView) };
}

export async function loadDriverCertificate(id, signal) {
    return certificateView(await getData('/me/disinfection-certificates/' + id, {}, signal));
}

export const registerDriverVehicle = (payload) => postData('/me/vehicles', payload);

export const loadTravelPlans = (signal) => getData('/me/travel-plans', {}, signal);
export const startTravelPlan = (vehicleId, payload) => postData(`/me/vehicles/${vehicleId}/travel-plan`, payload);
export const finishTravelPlan = (vehicleId, planId) => postData(`/me/vehicles/${vehicleId}/travel-plan/${planId}/finish`, {});
