// 소독설비 모니터링은 후속 API 연동 항목입니다. 아래 설비, 센서, 알림은 시안 검증용 합성 자료입니다.
export const HUB_EQUIPMENT_STATES = {
  normal: { label: '정상', tone: 'normal' },
  warning: { label: '주의', tone: 'inspection' },
  fault: { label: '이상', tone: 'stopped' },
}

// null은 해당 설비에서 측정하지 않는 항목입니다. 0처럼 실제 측정값인 숫자와 구분합니다.
export const HUB_EQUIPMENT = [
  { id: 'entry-spray', name: '소독살포장치(입구)', status: 'normal', temp: 24.6, pressure: 0.43, level: 72, flow: 38.1 },
  { id: 'pressure-pump', name: '고압분무펌프', status: 'warning', temp: 24.8, pressure: 0.28, level: 68, flow: 37.5, note: '분사 압력이 기준 0.30 MPa보다 낮아 점검이 필요합니다.' },
  { id: 'vehicle-sensor', name: '차량감지센서', status: 'normal', temp: null, pressure: null, level: null, flow: null },
  { id: 'chemical-supply', name: '약품공급장치', status: 'normal', temp: 23.9, pressure: null, level: 68, flow: null },
  { id: 'left-nozzle', name: '고압세척노즐(좌)', status: 'normal', temp: 24.7, pressure: 0.44, level: null, flow: 37.8 },
  { id: 'right-nozzle', name: '고압세척노즐(우)', status: 'normal', temp: 24.6, pressure: 0.44, level: null, flow: 37.6 },
].map((row) => ({ runtime: '05:32:10', ...row }))

// 센서 카드와 차트의 현재값은 같은 배열의 마지막 측정값에서 읽습니다.
// 설비 표의 압력은 개별 설비의 상태이므로, 시설 대표 센서값과 별도로 표시합니다.
export const HUB_SENSOR_SERIES = [
  {
    id: 'temperature', label: '소독수 온도', title: '온도 추이 (소독수)', unit: '°C',
    threshold: '설정 범위 · 20 ~ 30 °C', min: 15, max: 35, divisions: 4, decimals: 1, tone: 'blue',
    values: [23.3, 24.1, 23.8, 24.9, 24.0, 24.8, 25.0, 24.7, 23.9, 23.6, 24.1, 25.1, 24.8],
  },
  {
    id: 'pressure', label: '분사 압력', title: '압력 추이 (대표 센서)', unit: 'MPa',
    threshold: '설정 범위 · 0.30 ~ 0.50 MPa', min: 0.20, max: 0.60, divisions: 4, decimals: 2, tone: 'green',
    values: [0.41, 0.44, 0.43, 0.47, 0.42, 0.43, 0.41, 0.46, 0.45, 0.42, 0.43, 0.46, 0.42],
  },
  {
    id: 'level', label: '약제 잔량', title: '약제 잔량 추이', unit: '%',
    threshold: '경고 기준 · 20% 이하', min: 0, max: 100, divisions: 5, decimals: 0, tone: 'purple',
    values: [82, 82, 80, 79, 78, 75, 74, 72, 72, 70, 69, 69, 68],
  },
  {
    id: 'flow', label: '분사 유량', unit: 'L/min',
    threshold: '설정 범위 · 30 ~ 50 L/min', decimals: 1, values: [37.5],
  },
]

export const HUB_EQUIPMENT_ALERTS = [
  { id: 'pressure', time: '14:25', severity: 'warning', title: '고압분무펌프 압력 저하',
    description: '현재 0.28 MPa (기준 0.30 MPa 이하)', equipmentId: 'pressure-pump' },
  { id: 'level', time: '13:47', severity: 'warning', title: '약제 잔량 부족',
    description: '당시 18% (경고 기준 20% 이하)', equipmentId: 'chemical-supply' },
  { id: 'temperature', time: '12:06', severity: 'info', title: '소독수 온도 일시 변동',
    description: '최대 31.2 °C (설정 범위 초과)', equipmentId: 'entry-spray' },
]
