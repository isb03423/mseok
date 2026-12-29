// API-13(GET /api/v1/biosecurity-violations)에 연결하기 전 사용하는 합성 탐지 자료입니다.
export const VIOLATION_TYPES = {
  NO_RECORD: { label: '소독 이력 없음' },
  UNREGISTERED: { label: '미등록 차량' },
  ENTRY_REJECTED: { label: '진입 거절 차량' },
}

export const VIOLATION_STATES = {
  required: { label: '확인 필요', tone: 'stopped' },
  reviewing: { label: '확인 중', tone: 'inspection' },
  resolved: { label: '조치 완료', tone: 'normal' },
}

// 첫 네 행은 시안의 대표 상황입니다. 나머지는 집계와 페이지 이동 검증에 쓸 합성 차량입니다.
const firstCases = [
  ['83다 9012', 'NO_RECORD', '14:26', 'required'],
  ['92바 3456', 'NO_RECORD', '13:50', 'reviewing'],
  ['91나 5678', 'UNREGISTERED', '11:12', 'required'],
  ['85버 7789', 'UNREGISTERED', '10:05', 'resolved'],
]
// 축산관계시설 출입 차량에서 검출되는 유형을 시연 집계에 사용합니다.
const remainingTypes = [...Array(11).fill('NO_RECORD'), ...Array(8).fill('UNREGISTERED'),
  ...Array(2).fill('ENTRY_REJECTED')]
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
    // 발생일과 시각을 별도로 보관해 날짜 조회와 화면 표시에서 함께 사용합니다.
    time,
    date: '2026-12-10',
    vehicleId: index === 0 ? 'track-hongseong' : index === 1 ? 'track-boryeong' : null,
    status,
    // 거절된 차량은 시설에 들어간 것으로 표시하지 않습니다.
    visit: '2026.12.10 ' + time + (type === 'ENTRY_REJECTED' ? ' 축산관계시설 진입 거절' : ' 축산관계시설 진입'),
  }),
)
