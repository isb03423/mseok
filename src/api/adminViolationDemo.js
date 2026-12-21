// API-13(GET /api/v1/biosecurity-violations)에 연결하기 전 사용하는 합성 탐지 자료입니다.
export const VIOLATION_TYPES = {
  NO_RECORD: { label: '소독 기록 없음', record: '연계 기록 없음' },
  UNREGISTERED: { label: '미등록 차량', record: '차량 등록 정보 없음' },
}

export const VIOLATION_STATES = {
  required: { label: '확인 필요', tone: 'stopped' },
  reviewing: { label: '확인 중', tone: 'inspection' },
  resolved: { label: '확인 완료', tone: 'normal' },
}

// 첫 네 행은 시안의 대표 상황입니다. 나머지는 집계와 페이지 이동 검증에 쓸 합성 차량입니다.
const firstCases = [
  ['83다 9012', 'NO_RECORD', '14:26', 'required'],
  ['92바 3456', 'NO_RECORD', '13:50', 'reviewing'],
  ['91나 5678', 'UNREGISTERED', '11:12', 'required'],
  ['85버 7789', 'UNREGISTERED', '10:05', 'resolved'],
]
// 농가 출입 차량에서 검출되는 두 가지 유형만 시연 집계에 사용합니다.
const remainingTypes = [...Array(11).fill('NO_RECORD'), ...Array(12).fill('UNREGISTERED')]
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
    date: '2026-12-10',
    vehicleId: index === 0 ? 'track-hongseong' : index === 1 ? 'track-boryeong' : null,
    status,
    visit: '2026.12.10 ' + time + ' 농가 진입',
    record: status === 'resolved' ? '소독·출입 기록 대조 완료' : VIOLATION_TYPES[type].record,
  }),
)
