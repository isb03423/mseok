import { api } from './client.js';
import { disinfectionLocality } from '../constants/koreanDistricts.js';
import { openSharedSseStream } from './sharedSse.js';

// 공통 성공 응답에서 화면에 필요한 data만 꺼냅니다. 비어 있는 필터는 서버 기본값을 사용합니다.
export async function getData(path, params = {}, signal) {
    const selected = Object.fromEntries(Object.entries(params).filter(([, value]) => value !== ''));
    const envelope = await api.get(path, { params: selected, signal });
    if (envelope?.code !== 'SUCCESS') throw new Error('Invalid API response');
    return envelope.data;
}

export async function postData(path, body) {
    return (await api.post(path, body)).data;
}

export const loadDashboard = (hub, params, signal) =>
    getData(hub ? '/hub/dashboard' : '/admin/dashboard', params, signal);
export const loadVehicles = (params, signal) => getData('/admin/vehicles', params, signal);
export const loadCertificateDestinations = (signal) => getData('/hub/disinfection-certificates/destinations', {}, signal);
export const loadRouteVehicles = (params, signal) => getData('/admin/gps/route-vehicles', params, signal);
export const loadVehicle = (id, signal) => getData('/admin/vehicles/' + id, {}, signal);
export const loadVehicleVisits = (id, params, signal) => getData('/admin/vehicles/' + id + '/visits', params, signal);
export const loadVisits = (hub, params, signal) => getData(hub ? '/hub/visits' : '/admin/visits', params, signal);
export const decideVisitEntry = async (visitId, body) =>
    (await api.patch(`/hub/visits/${visitId}/entry-decision`, body)).data;
export const loadFacilities = (params, signal) => getData('/admin/facilities', params, signal);
export const syncFacilities = (facilityType) =>
    postData('/admin/facilities/sync?' + new URLSearchParams({ facilityType }));
// 출입 이력에 연결된 필증을 로그인 역할에 맞는 기존 상세 API로 조회합니다.
export const loadVisitCertificate = (hub, id, signal) =>
    getData(`/${hub ? 'hub' : 'admin'}/disinfection-certificates/${id}`, {}, signal);
export const loadCertificatePersonalInformation = (id, signal) =>
    getData(`/admin/disinfection-certificates/${id}/personal-information`, {}, signal);
export const DISINFECTION_ZONE_OPTIONS = ['발생지', '위험지역', '관리지역', '기타'];

export function displayDisinfectionRegion(certificate) {
    const selected = certificate?.disinfectionZoneType?.split(',').map((zone) => zone.trim()) ?? [];
    // 발급 당시 주소와 사용자 선택을 따로 표시해 항목이 없으면 구분자도 생략합니다.
    const address = certificate?.facilityAddress?.trim();
    const locality = disinfectionLocality(address) || address;
    // 기존 필증에서 지역명으로 입력한 주소는 이전과 같은 행정구역 단위로 표시합니다.
    const name = certificate?.regionName?.trim();
    const other = address ? name : disinfectionLocality(name) || name;
    const zones = DISINFECTION_ZONE_OPTIONS.filter((zone) => selected.includes(zone))
        .map((zone) => zone === '기타' && other ? `기타(${other})` : zone)
        .join(', ');
    return [locality, zones].filter(Boolean).join(' | ');
}
export const loadNotifications = (params, signal) => getData('/notifications', params, signal);
export const markNotificationRead = (notificationId) => api.patch('/notifications/' + notificationId + '/read');
export const markAllNotificationsRead = () => api.patch('/notifications/read-all');
export const subscribeNotifications = (options, account) => {
    const scope = account?.userId != null
        ? JSON.stringify(['notifications', account.userId, account.role, account.facilityId ?? null])
        : null;
    return openSharedSseStream('/notifications/stream', scope, {
        ...options,
        // 다른 탭은 알림 종류와 ID만 받아 필요한 화면을 다시 조회합니다.
        forwardEvent: ({ event, id, data }) => {
            if (event === 'resync') return { event, id };
            if (event !== 'notification') return null;
            try {
                const category = JSON.parse(data)?.category;
                return typeof category === 'string' ? { event, id, category } : { event, id };
            } catch {
                return { event, id };
            }
        },
    });
};
export const subscribePlateEvents = (facilityId, options) => {
    const query = facilityId == null ? '' : '?' + new URLSearchParams({ facilityId });
    const scope = facilityId == null ? null : JSON.stringify(['plate-events', facilityId]);
    return openSharedSseStream('/hub/plate-events/stream' + query, scope, {
        ...options,
        forwardEvent: ({ event, data }) => {
            if (event !== 'plate-event') return null;
            try {
                const { eventId, recognizedAt } = JSON.parse(data);
                // 지연 저장된 인식도 기존 조회 커서에서 다시 읽도록 최소 정보만 전달합니다.
                return { event, data: JSON.stringify({ eventId, recognizedAt }) };
            } catch {
                return null;
            }
        },
    });
};

// 기존 스크롤 표와 선택 상자는 페이지 조작 없이 전체 서버 결과를 사용합니다.
export async function loadAllPages(load, params, signal) {
    const first = await load({ ...params, page: 0, size: 100 }, signal);
    const items = [...first.items];
    for (let page = 1; page < (first.pageInfo?.totalPages ?? 1); page++) {
        const result = await load({ ...params, page, size: 100 }, signal);
        items.push(...result.items);
    }
    return { ...first, items };
}

const calendar = new Intl.DateTimeFormat('sv-SE', {
    timeZone: 'Asia/Seoul',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
});
// 일부 업무 응답은 UTC이고 일부는 KST입니다. 화면에서는 둘 다 한국 시각으로 표시합니다.
export const kstDateTime = (value) => (value ? calendar.format(new Date(value)).replace(' ', 'T') : '');
export const datePart = (value) => kstDateTime(value).slice(0, 10);
export const timePart = (value) => kstDateTime(value).slice(11, 16);
export const displayDateTime = (value) =>
    value ? kstDateTime(value).slice(0, 16).replaceAll('-', '.').replace('T', ' ') : '—';
// 헤더 알림처럼 좁은 공간에서는 오늘·어제·올해 날짜를 구분해 시간과 함께 표시합니다.
export function displayAlertTime(value, now = new Date()) {
    if (!value) return '—';
    const target = kstDateTime(value);
    const today = kstDateTime(now).slice(0, 10);
    const targetDate = target.slice(0, 10);
    const hhmm = target.slice(11, 16);
    if (targetDate === today) return `오늘 ${hhmm}`;
    const yesterday = kstDateTime(new Date(now.getTime() - 86_400_000)).slice(0, 10);
    if (targetDate === yesterday) return `어제 ${hhmm}`;
    if (targetDate.slice(0, 4) === today.slice(0, 4)) {
        return `${targetDate.slice(5).replace('-', '.')} ${hhmm}`;
    }
    return `${targetDate.replaceAll('-', '.')} ${hhmm}`;
}
export const facilityLabel = (value) =>
    ({
        DISINFECTION_HUB: '거점소독시설',
        CHECKPOINT: '통제초소',
        LIVESTOCK_FACILITY: '축산시설',
    })[value] ??
    value ??
    '—';
export const vehicleStatusLabels = { ACTIVE: '등록', SUSPENDED: '정지', CANCELLED: '등록 취소' };
export const reviewLabels = { PENDING: '확인 필요', IN_PROGRESS: '확인 중', DONE: '조치 완료' };
export const violationLabels = {
    NO_RECORD: '소독 이력 없음',
    EXPIRED: '소독필증 만료',
    CERTIFICATE_USED: '소독필증 없음',
    UNREGISTERED: '미등록 차량',
    NO_REDISINFECT_AFTER_RISK: '위험지역 방문 후 재소독 미확인',
    ENTRY_REJECTED: '진입 거절 차량',
};
export const vehicleTypes = {
    VT01: '가축 운반',
    VT02: '원유 운반',
    VT03: '알 운반',
    VT04: '동물(의)약품 운반',
    VT05: '사료 운반',
    VT06: '조사료 운반',
    VT07: '가축분뇨 운반',
    VT08: '왕겨·쌀겨·톱밥·깔짚 운반',
    VT09: '퇴비 운반',
    VT10: '난좌 운반',
    VT11: '가금부산물 운반',
    VT12: '가축사체 운반',
    VT13: '진료, 예방접종',
    VT14: '인공수정',
    VT15: '컨설팅',
    VT16: '시료채취, 방역',
    VT17: '기계수리',
    VT18: '가금 출하·상하차 등을 위한 인력 운송',
    VT19: '가축사육시설의 운영·관리',
};
