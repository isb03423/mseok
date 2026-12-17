// 거점 종합현황의 시연용 집계입니다. 서버에서 집계를 받게 되면 같은 항목에 응답 값을 연결합니다.
export const HUB_OVERVIEW = {
  certificates: 312,
  changes: {
    entries: '+28대 (+9.8%)',
    certificates: '+27건 (+9.5%)',
    compliance: '+0.6%p',
    suspects: '+1건',
  },
  processing: [
    { label: '정상 소독', count: 310, color: 'normal', compliant: true },
    { label: '재소독', count: 2, color: 'retry', compliant: false },
    { label: '소독 미이행', count: 0, color: 'failed', compliant: false },
  ],
  hourly: [28, 36, 44, 58, 52, 48, 46].map((count, index) => ({
    hour: String(index + 8).padStart(2, '0') + '시',
    count,
  })),
  equipment: [
    { name: '고압분무펌프', metric: '압력 7.8 bar · 진동 0.12 mm/s', status: '정상', icon: 'pump' },
    { name: '소독살포장치', metric: '살포량 12.5 L/min', status: '정상', icon: 'spray' },
    { name: '약품공급장치', metric: '약품량 78%', status: '정상', icon: 'supply' },
    { name: '차량감지센서', metric: '인식율 99.8%', status: '정상', icon: 'sensor' },
  ],
  maintenance: {
    counts: [
      { label: '정상', count: 5, tone: 'normal' },
      { label: '주의', count: 1, tone: 'retry' },
      { label: '고위험', count: 0, tone: 'failed' },
    ],
    warning: {
      title: '고압분무펌프 성능 저하 의심',
      date: '7일 이내 (2026.12.17)',
      action: '압력 및 진동 상태 점검',
    },
  },
  // 차량번호와 시설 기록은 화면 검증을 위해 만든 합성 값입니다.
  recent: [
    {
      plate: '80가 1234',
      time: '2026.12.10 14:28',
      kind: '가축 운반 차량',
      status: '정상',
      certificate: '발급완료',
    },
    {
      plate: '92바 5678',
      time: '2026.12.10 14:21',
      kind: '사료 운반 차량',
      status: '정상',
      certificate: '발급완료',
    },
    {
      plate: '85다 3344',
      time: '2026.12.10 14:15',
      kind: '분뇨 운반 차량',
      status: '정상',
      certificate: '발급완료',
    },
    {
      plate: '83다 9012',
      time: '2026.12.10 14:02',
      kind: '가축 운반 차량',
      status: '정상',
      certificate: '발급완료',
    },
  ],
  suspects: [
    {
      plate: '77가 2468',
      time: '2026.12.10 14:20',
      reason: '소독필증 미발급',
      status: '확인 필요',
      tone: 'failed',
    },
    {
      plate: '45버 7789',
      time: '2026.12.10 13:42',
      reason: '소독 이력 불일치 (소독 후 경로 미일치)',
      status: '확인 중',
      tone: 'retry',
    },
  ],
}

// 거점 관리자에게 보여 줄 알림만 별도로 둡니다.
export const HUB_OVERVIEW_ALERTS = [
  { text: '고압분무펌프 성능 저하 의심', time: '14:25', severity: 'warning', unread: true },
  { text: '소독필증 미발급 차량 확인 필요', time: '14:20', severity: 'urgent', unread: true },
  { text: '소독 이력 불일치 차량 확인 중', time: '13:42', severity: 'warning', unread: true },
]
