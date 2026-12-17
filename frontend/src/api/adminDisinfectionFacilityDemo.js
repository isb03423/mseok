// 관리자 시설 현황 명세(API-17: GET /api/v1/admin/facilities)를 참고한 시연 데이터입니다.
// 기준 집계는 화면 시안의 수치이며, 표와 지도에는 아래의 합성 시설만 표시합니다.
export const ADMIN_DISINFECTION_TOTALS = { normal: 128, inspection: 3, stopped: 1 }
// 시설 목록과 지도 툴팁에서 운영 상태의 전체 이름을 표시합니다.
export const FACILITY_STATES = {
  normal: { summary: '정상 운영', label: '정상 운영' },
  inspection: { summary: '점검 중', label: '점검 중' },
  stopped: { summary: '운영 중단', label: '운영 중단' },
}

// 지역명에 맞춘 합성 좌표를 사용합니다. 실제 시설 위치를 나타내지 않습니다.
const demoRows = [
  ['홍성', '충청남도', '홍성군', 'normal', 284, '2026.12.09', 36.6012, 126.6608],
  ['보령', '충청남도', '보령시', 'inspection', 156, '2026.12.09', 36.3333, 126.6110],
  ['청양', '충청남도', '청양군', 'normal', 198, '2026.12.08', 36.4593, 126.8024],
  ['논산', '충청남도', '논산시', 'normal', 312, '2026.12.09', 36.2032, 127.0846],
  ['공주', '충청남도', '공주시', 'stopped', 0, '2026.12.08', 36.4464, 127.1190],
  ['춘천', '강원특별자치도', '춘천시', 'normal', 274, '2026.12.09', 37.8813, 127.7298],
  ['이천', '경기도', '이천시', 'normal', 241, '2026.12.09', 37.2782, 127.4425],
  ['충주', '충청북도', '충주시', 'normal', 185, '2026.12.07', 36.9911, 127.9259],
  ['안동', '경상북도', '안동시', 'normal', 205, '2026.12.08', 36.5684, 128.7295],
  ['상주', '경상북도', '상주시', 'normal', 181, '2026.12.06', 36.4109, 128.1592],
  ['완주', '전북특별자치도', '완주군', 'normal', 221, '2026.12.09', 35.8911, 127.2536],
  ['나주', '전라남도', '나주시', 'normal', 163, '2026.12.09', 35.0159, 126.7110],
  ['진주', '경상남도', '진주시', 'normal', 194, '2026.12.08', 35.1805, 128.1066],
  ['양산', '경상남도', '양산시', 'normal', 182, '2026.12.08', 35.3350, 129.0373],
]

export const ADMIN_DISINFECTION_FACILITIES = demoRows.map(
  ([city, province, district, status, disinfections, inspectedAt, latitude, longitude], index) => ({
    id: 'facility-demo-' + (index + 1),
    name: city + ' 거점소독시설',
    province,
    district,
    status,
    disinfections,
    inspectedAt,
    latitude,
    longitude,
  }),
)
