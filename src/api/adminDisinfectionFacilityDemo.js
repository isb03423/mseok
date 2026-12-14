// 관리자 시설 현황 명세(API-17: GET /api/v1/admin/facilities)를 참고한 시연 데이터입니다.
// 기준 집계는 화면 시안의 수치이며, 표와 지도에는 아래의 합성 시설만 표시합니다.
export const ADMIN_DISINFECTION_TOTALS = { normal: 128, inspection: 3, stopped: 1 }
export const FACILITY_STATES = {
  normal: { summary: '정상 운영', label: '정상' },
  inspection: { summary: '점검 중', label: '점검' },
  stopped: { summary: '운영 중단', label: '중단' },
}

// x, y는 실제 GPS 좌표가 아니라 SVG 도식 안에서 마커를 놓을 위치입니다.
const demoRows = [
  ['홍성', '충청남도', '홍성군', 'normal', 284, '2026.12.09', 93, 103],
  ['보령', '충청남도', '보령시', 'inspection', 156, '2026.12.09', 98, 126],
  ['청양', '충청남도', '청양군', 'normal', 198, '2026.12.08', 116, 111],
  ['논산', '충청남도', '논산시', 'normal', 312, '2026.12.09', 119, 143],
  ['공주', '충청남도', '공주시', 'stopped', 0, '2026.12.08', 122, 122],
  ['춘천', '강원특별자치도', '춘천시', 'normal', 274, '2026.12.09', 145, 48],
  ['이천', '경기도', '이천시', 'normal', 241, '2026.12.09', 111, 69],
  ['충주', '충청북도', '충주시', 'normal', 185, '2026.12.07', 144, 86],
  ['안동', '경상북도', '안동시', 'normal', 205, '2026.12.08', 166, 112],
  ['상주', '경상북도', '상주시', 'normal', 181, '2026.12.06', 149, 126],
  ['완주', '전북특별자치도', '완주군', 'normal', 221, '2026.12.09', 100, 159],
  ['나주', '전라남도', '나주시', 'normal', 163, '2026.12.09', 90, 182],
  ['진주', '경상남도', '진주시', 'normal', 194, '2026.12.08', 149, 172],
  ['양산', '경상남도', '양산시', 'normal', 182, '2026.12.08', 174, 160],
]

export const ADMIN_DISINFECTION_FACILITIES = demoRows.map(
  ([city, province, district, status, disinfections, inspectedAt, x, y], index) => ({
    id: 'facility-demo-' + (index + 1),
    name: city + ' 거점소독시설',
    province,
    district,
    status,
    disinfections,
    inspectedAt,
    x,
    y,
  }),
)
