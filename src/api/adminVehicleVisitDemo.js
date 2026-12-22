// API-15는 차량 ID별 이력 경로입니다. 아래 전국 조회 화면은 시안 검증용 합성 기록으로 동작합니다.
export const ADMIN_VISIT_SUMMARY = [
  { label: '금일 출입 기록', count: '18,421', change: '전일 대비 +1,384건 (+8.1%)', icon: 'truck' },
  { label: '소독 이력 확인', count: '18,394', change: '전일 대비 +1,372건 (+8.1%)', icon: 'check' },
  { label: '소독 이력 미확인', count: '27', change: '전일 대비 +6건 (+28.6%)', icon: 'alert' },
  { label: '누적 출입 기록', count: '502,186', change: '', icon: 'total' },
]

// 날짜는 정렬과 기간 비교에 사용하고, 필증이 있는 시연 건에는 연결 ID를 함께 둡니다.
const fixtures = [
  // 첫 방문의 OCR 번호는 달랐지만 정정된 번호를 목록과 검색에 사용합니다.
  ['2026-12-10T14:28:15', '83다 9012', '가축 운반', '홍성 거점소독시설', '충청남도', '입차', true, 'hub-visit-284'],
  ['2026-12-10T14:21:32', '92바 3456', '사료 운반', '보령 거점소독시설', '충청남도', '출차', true, 'hub-visit-283'],
  ['2026-12-10T13:47:10', '91나 5678', '가축분뇨 운반', '예산 통제초소', '충청남도', '통과', false],
  ['2026-12-10T13:26:42', '45버 7789', '가축 운반', '청양 거점소독시설', '충청남도', '입차', true],
  ['2026-12-10T13:02:18', '77가 2468', '사료 운반', '공주 통제초소', '충청남도', '통과', true],
  ['2026-12-10T12:55:07', '62나 1184', '가축 운반', '논산 거점소독시설', '충청남도', '출차', true],
  [
    '2026-12-10T12:37:44',
    '98머 3321',
    '가축분뇨 운반',
    '세종 통제초소',
    '세종특별자치시',
    '통과',
    true,
  ],
  ['2026-12-10T12:11:09', '34호 7710', '가축 운반', '아산 거점소독시설', '충청남도', '입차', true],
  ['2026-12-10T11:58:27', '19러 4507', '사료 운반', '당진 통제초소', '충청남도', '통과', false],
  ['2026-12-10T11:42:33', '28모 9901', '가축 운반', '천안 거점소독시설', '충청남도', '출차', true],
  ['2026-12-09T16:32:21', '31가 4832', '사료 운반', '이천 거점소독시설', '경기도', '입차', true],
  [
    '2026-12-08T10:07:12',
    '61가 7519',
    '가축 운반',
    '완주 통제초소',
    '전북특별자치도',
    '통과',
    false,
  ],
  // 실제 목록 API와 같이 번호판을 읽지 못한 건은 조회 결과를 만들 때 제외합니다.
  ['2026-12-10T09:00:00', '', '', '홍성 거점소독시설', '충청남도', '입차', false],
]

export const ADMIN_VEHICLE_VISITS = fixtures.filter(([, plate]) => Boolean(plate)).map(
  ([time, plate, vehicleType, facility, region, direction, confirmed, certificateId = null], index) => ({
    id: index + 1,
    time,
    plate,
    recognizedPlate: index === 0 ? '83다 9013' : plate,
    correctedPlate: index === 0 ? plate : null,
    // 미등록·저신뢰도 인식도 번호가 있으면 출입 이력에 포함합니다.
    registered: index !== 2,
    recognitionStatus: index === 2 ? 'LOW_CONFIDENCE' : 'SUCCESS',
    vehicleType,
    facility,
    region,
    direction,
    confirmed,
    certificateId,
    facilityType: direction === '통과' ? '통제초소' : '거점소독시설',
  }),
)
