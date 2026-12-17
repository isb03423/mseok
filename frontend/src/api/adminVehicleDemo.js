// API-14는 GET /api/v1/admin/vehicles, API-15는 GET /api/v1/admin/vehicles/{vehicleId}/visits입니다.
// 명세의 JSON 필드가 확정되기 전까지 화면에 필요한 값은 이 시연용 데이터에서 제공합니다.
export const ADMIN_VEHICLE_SUMMARY = [
  { label: '전체 등록 차량', count: '86,247', rate: '', mark: 'truck' },
  { label: '정상 등록', count: '85,812', rate: '99.5%', mark: 'normal' },
  { label: 'GPS 장착 차량', count: '84,632', rate: '98.1%', mark: 'gps' },
  { label: '등록정보 확인 필요', count: '435', rate: '0.5%', mark: 'alert' },
]

// 각 행은 합성 차량번호, 차종, 용도, 지역, 장착 여부와 등록일을 담습니다.
const fixtures = [
  ['83다 9012', '화물(5톤)', '가축 운반', '충청남도 홍성군', true, '2026-11-28'],
  ['92바 3456', '화물(11톤)', '사료 운반', '충청남도 보령시', true, '2026-11-27'],
  ['91나 5678', '화물(8톤)', '분뇨 운반', '충청남도 예산군', true, '2026-11-27'],
  ['85버 7789', '화물(5톤)', '가축 운반', '충청남도 청양군', false, '2026-11-26'],
  ['77가 2468', '화물(12톤)', '사료 운반', '충청남도 공주시', true, '2026-11-26'],
  ['34나 1357', '화물(5톤)', '가축 운반', '전북특별자치도 완주군', true, '2026-11-25'],
  ['56다 4821', '화물(8톤)', '분뇨 운반', '경상북도 상주시', true, '2026-11-25'],
  ['28버 7930', '화물(11톤)', '사료 운반', '경기도 이천시', true, '2026-11-24'],
  ['64서 3091', '화물(5톤)', '가축 운반', '충청북도 진천군', false, '2026-11-24'],
  ['19가 6674', '화물(8톤)', '분뇨 운반', '전라남도 나주시', true, '2026-11-23'],
  ['48나 7162', '화물(5톤)', '가축 운반', '충청남도 홍성군', false, '2026-11-23', '확인 필요'],
  ['29다 7351', '화물(8톤)', '사료 운반', '경기도 이천시', true, '2026-11-22', '확인 필요'],
]

// 표에는 전체 지역명을 사용하고, 조회 조건은 이 이름을 시·도와 시·군·구 두 값으로 나누어 사용합니다.
export const ADMIN_VEHICLES = fixtures.map(
  ([plate, type, purpose, region, gps, date, status = '등록'], index) => ({
    id: 'demo-vehicle-' + (index + 1),
    plate,
    type,
    purpose,
    region,
    province: region.split(' ')[0],
    district: region.split(' ')[1],
    gps,
    date,
    status,
    owner: index === 0 ? '홍성축산운송(주)' : '테스트 운송사',
    phone: index === 0 ? '041-632-****' : '010-****-0000',
    lastGps: gps ? '2026.12.10 14:28:15' : '',
  }),
)

// 조회 결과에서 선택한 차량 ID로만 최근 이력을 찾습니다. 이력이 없는 차량은 빈 목록을 돌려줍니다.
export function getAdminVehicleDemoVisits(vehicleId) {
  if (vehicleId !== ADMIN_VEHICLES[0].id) return []
  return [
    { type: '최근 출입시설', content: '홍성 거점소독시설', time: '2026.12.10 14:28' },
    { type: '최근 소독 이력', content: '확인', time: '2026.12.10 09:52' },
  ]
}
