// API-13은 방역 미이행 결과 조회용입니다. 이 파일은 담당 시설 화면을 검증하기 위한 합성 자료입니다.
export const HUB_NORMAL_VEHICLES = 281

export const HUB_DETECTION_STATES = {
  suspected: { label: '미이행 의심', tone: 'stopped' },
  review: { label: '확인 필요', tone: 'inspection' },
  resolved: { label: '조치 완료', tone: 'normal' },
}

export const HUB_FACILITY_EQUIPMENT = [
  '소독살포장치',
  '고압분무펌프',
  '차량감지센서',
  '약품공급장치',
]

export const HUB_RECENT_DETECTIONS = [
  {
    date: '2026.12.09 14:40:21',
    plate: '12가 3456',
    reason: '소독필증 미발급',
    result: '조치 완료 (필증 발급)',
    tone: 'normal',
  },
  {
    date: '2026.12.09 11:15:37',
    plate: '77가 2468',
    reason: '소독 기준 미달(약품 농도)',
    result: '조치 완료 (재소독)',
    tone: 'normal',
  },
  {
    date: '2026.12.08 15:03:26',
    plate: '92버 3344',
    reason: '소독 미실시 추정',
    result: '출입 제한',
    tone: 'stopped',
  },
]

// 조치 기록은 차량마다 독립적으로 쌓입니다. 이 함수를 다시 호출하면 새 시연 목록을 받습니다.
export function createHubDetections() {
  return [
    {
      id: 'hub-detection-1',
      plate: '83다 9012',
      time: '2026.12.10 14:25:18',
      kind: '가축 운반 차량',
      reason: '소독필증 미발급',
      status: 'suspected',
      registered: true,
      lastDisinfection: '2026.12.08 10:20 (2일 전)',
      certificate: '미발급',
      explanation: '금일 시설 통과 후 소독필증 미발급으로 방역 미이행이 의심됩니다.',
      visits: [
        { time: '2026.12.10 14:25', detail: '홍성 거점소독시설 통과' },
        { time: '2026.12.08 10:20', detail: '홍성 거점소독시설 소독 완료' },
      ],
      actions: [],
    },
    {
      id: 'hub-detection-2',
      plate: '45버 7789',
      time: '2026.12.10 13:52:07',
      kind: '사료 운반 차량',
      reason: '소독 기준 미달(시간)',
      status: 'review',
      registered: true,
      lastDisinfection: '2026.12.10 13:51',
      certificate: '미발급',
      explanation: '기록된 소독 시간이 기준에 미달해 소독 이력을 확인해야 합니다.',
      visits: [{ time: '2026.12.10 13:52', detail: '홍성 거점소독시설 진입' }],
      actions: [],
    },
    {
      id: 'hub-detection-3',
      plate: '91나 5678',
      time: '2026.12.10 11:28:34',
      kind: '가축 운반 차량',
      reason: '소독 미실시 추정',
      status: 'suspected',
      registered: true,
      lastDisinfection: '기록 없음',
      certificate: '미발급',
      explanation: '출입 기록과 연결된 소독 기록이 확인되지 않습니다.',
      visits: [{ time: '2026.12.10 11:28', detail: '홍성 거점소독시설 통과' }],
      actions: [],
    },
  ]
}

export const HUB_DETECTION_DAYS = [
  { label: '12/04', count: 1 },
  { label: '12/05', count: 2 },
  { label: '12/06', count: 1 },
  { label: '12/07', count: 3 },
  { label: '12/08', count: 4 },
  { label: '12/09', count: 2 },
]
