// API-13(GET /api/v1/biosecurity-violations)에 연결하기 전 사용하는 합성 탐지 자료입니다.
export const VIOLATION_TYPES = {
  missing: { label: '소독 이력 미확인', record: '연계 기록 없음' },
  expired: { label: '필증 유효기간 초과', record: '필증 유효기간 초과' },
  route: { label: '이동 경로 이상 의심', record: '소독 기록 확인 · 이동 경로 대조 필요' },
  mismatch: { label: '등록정보 불일치', record: '등록 차량 정보와 필증 정보 불일치' },
}

export const VIOLATION_STATES = {
  required: { label: '확인 필요', tone: 'stopped' },
  reviewing: { label: '확인 중', tone: 'inspection' },
  resolved: { label: '확인 완료', tone: 'normal' },
}

// 첫 네 행은 시안의 대표 상황입니다. 나머지는 집계와 페이지 이동 검증에 쓸 합성 차량입니다.
const firstCases = [
  ['83다 9012', 'missing', '14:26', 'required'],
  ['92바 3456', 'route', '13:50', 'reviewing'],
  ['91나 5678', 'expired', '11:12', 'required'],
  ['85버 7789', 'mismatch', '10:05', 'resolved'],
]
const remainingTypes = [
  ...Array(11).fill('missing'),
  ...Array(5).fill('expired'),
  ...Array(4).fill('route'),
  ...Array(3).fill('mismatch'),
]
const remainingCases = remainingTypes.map((type, index) => {
  const minute = 599 - index * 6
  const time =
    String(Math.floor(minute / 60)).padStart(2, '0') + ':' + String(minute % 60).padStart(2, '0')
  const status = index < 10 ? 'required' : index < 17 ? 'reviewing' : 'resolved'
  return [String(21 + index) + '가 ' + String(6001 + index), type, time, status]
})

export const ADMIN_VIOLATIONS = [...firstCases, ...remainingCases].map(
  ([plate, type, time, status], index) => ({
    id: 'violation-demo-' + (index + 1),
    plate,
    type,
    time,
    status,
    visit: '2026.12.10 ' + time + ' 축산관계시설 진입',
    record: status === 'resolved' ? '소독·출입 기록 대조 완료' : VIOLATION_TYPES[type].record,
  }),
)
