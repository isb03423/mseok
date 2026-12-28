// 화면 확인용 합성 자료입니다. 응답 형태는 서버 계약과 같아 화면이 한 가지 변환만 사용합니다.
const DECISIONS_KEY = 'mseok.livestock.demo-decisions';
const PROFILE = { userId: 'demo-livestock', userName: '김담당', facilityName: '김포 시범농장' };
const ARRIVALS = [
    {
        visitId: 'demo-1', arrivedAt: '2026-12-23T10:20:00+09:00', plateNumber: '12가 3456', vehicleType: 'VT01',
        judgmentReason: 'DISINFECT_OK', certificateId: 'demo-cert-1', validUntil: '2026-12-30T09:00:00+09:00',
        routeFrom: '김포 거점소독시설', routeTo: '김포 시범농장', canDecide: true,
    },
    {
        visitId: 'demo-2', arrivedAt: '2026-12-23T09:40:00+09:00', plateNumber: '34나 5678', vehicleType: 'VT05',
        judgmentReason: 'EXPIRED', certificateId: 'demo-cert-2', validUntil: '2026-12-17T09:00:00+09:00',
        routeFrom: null, routeTo: null, canDecide: false,
    },
    {
        visitId: 'demo-3', arrivedAt: '2026-12-23T09:05:00+09:00', plateNumber: '56다 7890', vehicleType: null,
        judgmentReason: 'UNREGISTERED', certificateId: null, validUntil: null,
        routeFrom: null, routeTo: null, canDecide: false,
    },
    // 등록된 차량도 소독필증이 없으면 진입을 통제합니다.
    {
        visitId: 'demo-4', arrivedAt: '2026-12-23T08:45:00+09:00', plateNumber: '00가 0004', vehicleType: 'VT01',
        judgmentReason: 'NO_RECORD', certificateId: null, validUntil: null,
        routeFrom: null, routeTo: null, canDecide: false,
    },
];

export function createLivestockDemoApi() {
    const decisions = () => JSON.parse(sessionStorage.getItem(DECISIONS_KEY) ?? '{}');
    function listArrivals() {
        const saved = decisions();
        return ARRIVALS.map((item) => ({
            ...item,
            decision: null,
            decisionReason: null,
            ...saved[item.visitId],
            canDecide: item.canDecide && !saved[item.visitId],
            canApprove: item.canDecide && !saved[item.visitId],
        }));
    }

    return {
        profile: () => PROFILE,
        loadArrivals() {
            return { items: listArrivals(), pageInfo: { page: 0, totalPages: 1 } };
        },
        loadArrivalCertificate(certificateId) {
            const item = ARRIVALS.find((arrival) => arrival.certificateId === certificateId);
            if (!item) throw new Error('필증이 없습니다.');
            const expired = item.judgmentReason === 'EXPIRED';
            return {
                certificateId,
                certificateNo: expired ? '20261210-001' : '20261223-001',
                plateNumber: item.plateNumber,
                vehicleType: item.vehicleType,
                facilityName: '김포 거점소독시설',
                disinfectedAt: expired ? '2026-12-10T09:00:00+09:00' : '2026-12-23T09:00:00+09:00',
                validUntil: item.validUntil,
                disinfectionNote: '차량 내외부 분무소독',
                regionName: '김포시',
                status: decisions()[item.visitId]?.decision === 'APPROVED' ? 'USED' : expired ? 'EXPIRED' : 'VALID',
                maskedDriverName: '김*석',
                maskedDriverPhone: '010-****-1234',
                routeFrom: item.routeFrom,
                routeTo: item.routeTo,
            };
        },
        decideArrival(visitId, { decision, reason }) {
            if (!listArrivals().find((item) => item.visitId === visitId)?.canDecide) {
                throw new Error('처리할 수 없는 방문입니다.');
            }
            sessionStorage.setItem(
                DECISIONS_KEY,
                JSON.stringify({ ...decisions(), [visitId]: { decision, decisionReason: reason } }),
            );
        },
    };
}
