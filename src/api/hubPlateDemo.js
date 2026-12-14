// API-07(GET /api/v1/hub/plate-events)은 담당 시설의 번호판 인식 기록에 해당합니다.
// 아래 자료는 실시간 장비 연결 전 화면을 검증하기 위한 합성 차량 및 소독 기록입니다.
export const PLATE_STATUS = {
  complete: { label: '소독 완료', tone: 'normal' },
  processing: { label: '소독 진행 중', tone: 'processing' },
  error: { label: '인식 오류', tone: 'stopped' },
}

const rows = [
  [
    '14:30:18',
    '83다 9012',
    '가축 운반 차량',
    '입차',
    'complete',
    '소독필증 발급 완료',
    '박시운',
    '돼지 운반',
    '홍성 → 예산',
    'LPR-20261210-0001',
  ],
  [
    '14:26:44',
    '12가 3456',
    '사료 운반 차량',
    '입차',
    'complete',
    '소독필증 발급 완료',
    '김시전',
    '사료 운반',
    '홍성 → 보령',
    'LPR-20261210-0002',
  ],
  [
    '14:21:03',
    '91나 5678',
    '분뇨 운반 차량',
    '출차',
    'complete',
    '출차 완료',
    '이시범',
    '분뇨 운반',
    '홍성 → 청양',
    'LPR-20261210-0003',
  ],
  [
    '14:16:37',
    '45버 7789',
    '가축 운반 차량',
    '입차',
    'processing',
    '소독 진행 중',
    '최시연',
    '가축 운반',
    '홍성 → 공주',
  ],
  ['14:12:09', '77가 2468', '사료 운반 차량', '입차', 'error', '번호판 재확인 필요', '', '', ''],
]

// 성명이 확인된 시연 기록에는 합성 연락처를 쓰고, 이미 발급된 기록에만 필증번호를 설정합니다.
export const HUB_PLATE_EVENTS = rows.map(
  ([time, plate, kind, direction, status, result, name, cargo, route, certificate], index) => ({
    id: 'plate-demo-' + (index + 1),
    date: '2026-12-10',
    time,
    plate,
    kind,
    direction,
    status,
    result,
    name,
    cargo,
    route,
    certificate,
    phone: name ? '010-0000-5678' : '',
    registered: status !== 'error',
  }),
)
