// API-01~04의 메서드와 경로는 명세 초안 기준입니다.
// 데이터 형태는 화면 시연용입니다. 실제 서버의 JSON 필드가 확정되면 이 모듈에서 변환합니다.
const VEHICLES_PATH = '/api/v1/me/vehicles';
const CERTIFICATES_PATH = '/api/v1/me/disinfection-certificates';

// 경로와 유효기간을 포함한 필증 정보는 화면 확인용 합성 자료입니다.
const DEMO_PLATE = '12가 3456';
const RECORDS = [
    {
        id: '20261210-001',
        date: '2026.12.10. 14:53',
        month: '2026.12',
        disinfectionRegion: '김포시',
        site: '김포 거점소독시설',
        route: '파주시 → 김포시',
        validUntil: '2026.12.17. 14:53',
    },
    {
        id: '20261110-001',
        date: '2026.11.10. 09:40',
        month: '2026.11',
        disinfectionRegion: '홍성군',
        site: '홍성 거점소독시설',
        route: '예산군 → 홍성군',
        validUntil: '2026.11.17. 09:40',
    },
];

// 시연 운행 상태만 탭에 저장해 새로고침 이후에도 모의 서버 응답을 복원합니다.
const RUNNING_KEY = 'mseok.driver.demo-running';
const ROUTE_KEY = 'mseok.driver.demo-route';
const TRAVEL_FACILITIES = {
    origins: [{ facilityId: 1, facilityName: '김포 거점소독시설', region: '김포시' }],
    destinations: [{ facilityId: 2, facilityName: '김포 시범농장', region: '김포시' }],
};
export function createDriverDemoApi() {
    const vehicle = { id: 'demo-vehicle-1', plate: DEMO_PLATE, type: '가축 운반', status: '등록' };
    function listVehicles() {
        return [{ ...vehicle, running: sessionStorage.getItem(RUNNING_KEY) === 'true' }];
    }

    function request(method, path, { plateNumber } = {}) {
        if (method === 'GET' && path === VEHICLES_PATH) return listVehicles();
        // 필증 목록에는 날짜, 시설명과 상세 조회에 필요한 ID만 담습니다.
        if (method === 'GET' && path === CERTIFICATES_PATH) {
            return plateNumber === DEMO_PLATE
                ? RECORDS.map(({ id, date, month, site }) => ({ id, date, month, site }))
                : [];
        }

        // 상세 데이터는 목록에서 선택한 필증 ID로 조회합니다.
        const record = RECORDS.find((item) => path === `${CERTIFICATES_PATH}/${encodeURIComponent(item.id)}`);
        if (method === 'GET' && record) {
            return {
                ...record,
                plate: DEMO_PLATE,
                type: '가축 운반',
                // 운전자 필증에 이름과 번호 전체를 표시하는 시연 값입니다.
                name: '김시석',
                phone: '010-0000-1234',
                treatment: '차량 내외부 분무소독',
            };
        }
        throw new Error('정의되지 않은 운전자 업무 요청입니다.');
    }

    // 화면은 아래 함수로 요청합니다. 공통 경로와 메서드는 여기에서 연결합니다.
    return {
        listVehicles: () => request('GET', VEHICLES_PATH),
        listTravelFacilities: () => TRAVEL_FACILITIES,
        async setRunning(vehicleId, running, { originFacilityId, destinationFacilityId } = {}) {
            if (vehicleId !== vehicle.id) throw new Error('등록된 차량이 없습니다.');
            if (running) {
                const origin = TRAVEL_FACILITIES.origins.find((item) => item.facilityId === originFacilityId);
                const destination = TRAVEL_FACILITIES.destinations.find(
                    (item) => item.facilityId === destinationFacilityId,
                );
                if (!origin || !destination) throw new Error('선택할 수 없는 시설입니다.');
                sessionStorage.setItem(
                    ROUTE_KEY,
                    JSON.stringify({ routeFrom: origin.facilityName, routeTo: destination.facilityName }),
                );
            } else {
                sessionStorage.removeItem(ROUTE_KEY);
            }
            sessionStorage.setItem(RUNNING_KEY, String(running));
            return listVehicles()[0];
        },
        listCertificates: (plateNumber) => request('GET', CERTIFICATES_PATH, { plateNumber }),
        getCertificate: (id) => request('GET', `${CERTIFICATES_PATH}/${encodeURIComponent(id)}`),
    };
}
