import { ADMIN_VEHICLE_VISITS } from './adminVehicleVisitDemo.js'
import { createHubDemoCertificateRows } from './hubCertificateIssueDemo.js'
import { loadDemoPlateCorrection } from './hubPlateDemo.js'

// API-14는 GET /api/v1/admin/vehicles, API-15는 GET /api/v1/admin/vehicles/{vehicleId}/visits입니다.
// 명세의 JSON 필드가 확정되기 전까지 화면에 필요한 값은 이 시연용 데이터에서 제공합니다.
export const ADMIN_VEHICLE_SUMMARY = [
  { label: '전체 등록 차량', count: '86,247', rate: '', mark: 'truck' },
  { label: '정상 등록', count: '85,812', rate: '99.5%', mark: 'normal' },
  { label: 'GPS 장착 차량', count: '84,632', rate: '98.1%', mark: 'gps' },
  { label: '등록정보 확인 필요', count: '435', rate: '0.5%', mark: 'alert' },
]

// 각 행은 합성 차량번호, 용도, 지역, 장착 여부와 등록일을 담습니다.
const fixtures = [
  ['83다 9012', '가축 운반', '충청남도 홍성군', true, '2026-11-28'],
  ['92바 3456', '사료 운반', '충청남도 보령시', true, '2026-11-27'],
  ['91나 5678', '가축분뇨 운반', '충청남도 예산군', true, '2026-11-27'],
  ['85버 7789', '가축 운반', '충청남도 청양군', false, '2026-11-26'],
  ['77가 2468', '사료 운반', '충청남도 공주시', true, '2026-11-26'],
  ['34나 1357', '가축 운반', '전북특별자치도 완주군', true, '2026-11-25'],
  ['56다 4821', '가축분뇨 운반', '경상북도 상주시', true, '2026-11-25'],
  ['28버 7930', '사료 운반', '경기도 이천시', true, '2026-11-24'],
  ['64서 3091', '가축 운반', '충청북도 진천군', false, '2026-11-24'],
  ['19가 6674', '가축분뇨 운반', '전라남도 나주시', true, '2026-11-23'],
  ['48나 7162', '가축 운반', '충청남도 홍성군', false, '2026-11-23', '정지'],
  ['29다 7351', '사료 운반', '경기도 이천시', true, '2026-11-22', '정지'],
]

// 조회 조건은 시연용 지역을 시·도와 시·군·구 두 값으로 나누어 사용합니다.
export const ADMIN_VEHICLES = fixtures.map(
  ([plate, purpose, region, gps, date, status = '등록'], index) => ({
    id: 'demo-vehicle-' + (index + 1),
    plate,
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

// 시연용 상세도 출입 이력 목록과 같은 방문 건 및 필증을 표시합니다.
export function getAdminVehicleDemoVisits(vehicleId) {
  const vehicle = ADMIN_VEHICLES.find((item) => item.id === vehicleId)
  if (!vehicle) return []
  const normalizePlate = (plate) => plate.replace(/\s/g, '')
  const certificates = new Map(createHubDemoCertificateRows().map((row) => [row.id, row.certificate]))
  return ADMIN_VEHICLE_VISITS.filter((visit) => {
    const plate = visit.certificateId === 'hub-visit-284' ? loadDemoPlateCorrection() || visit.plate : visit.plate
    return visit.registered && normalizePlate(plate) === normalizePlate(vehicle.plate)
  }).sort((left, right) => right.time.localeCompare(left.time)).slice(0, 5).map((visit) => ({
    id: visit.id,
    facilityName: visit.facility,
    certificateNo: certificates.get(visit.certificateId),
    time: visit.time.slice(0, 16).replaceAll('-', '.').replace('T', ' '),
  }))
}
