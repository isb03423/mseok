// 운영 GPS API가 연결되기 전 화면에 사용하는 합성 데이터입니다. 백분율과 전일 대비 수치는 시안 기준입니다.
export const GPS_SUMMARY = [
  {
    title: 'GPS 수신 차량',
    value: '84,632',
    rate: '98.1%',
    delta: '▲ 전일 대비 +1,982대 (+2.4%)',
    icon: 'pin',
  },
  {
    title: 'GPS 미수신 차량',
    value: '1,615',
    rate: '1.9%',
    delta: '▼ 전일 대비 -707대 (-30.4%)',
    icon: 'offline',
  },
  { title: '운행 중 차량', value: '18,421', delta: '▲ 전일 대비 +1,384대 (+8.1%)', icon: 'truck' },
  { title: '정차 중 차량', value: '64,596', delta: '▲ 전일 대비 +598대 (+0.9%)', icon: 'pause' },
  { title: '이상 의심 차량', value: '27', delta: '▲ 전일 대비 +6대 (+28.6%)', icon: 'alert' },
]

export const GPS_STATES = {
  moving: { label: '운행 중', count: '18,421' },
  parked: { label: '정차 중', count: '64,596' },
  alert: { label: '이상 의심', count: '27' },
  offline: { label: 'GPS 미수신', count: '1,615' },
}

// 공개 도로 주변의 합성 위·경도를 사용합니다. 실제 차량 위치 이력은 포함하지 않습니다.
const samples = [
  ['83다 9012', 'moving', '충남 홍성군', '가축 운반차량', 36.60550, 126.66800, 58],
  ['92바 3456', 'moving', '충남 보령시', '사료 운반차량', 36.35250, 126.60200, 47],
  ['91나 5678', 'offline', '전북 익산시', '분뇨 운반차량', 35.95300, 126.95600, null],
  ['85버 7789', 'parked', '충북 청주시', '가축 운반차량', 36.64200, 127.48700, 0],
  ['77가 2468', 'moving', '경북 김천시', '사료 운반차량', 36.13900, 128.11000, 51],
  ['34저 1123', 'parked', '경기 안성시', '가축 운반차량', 37.00800, 127.28100, 0],
  ['62너 3345', 'moving', '전남 나주시', '가축 운반차량', 35.02300, 126.72700, 38],
  ['19도 6677', 'parked', '경남 진주시', '분뇨 운반차량', 35.18800, 128.10400, 0],
  ['40무 9981', 'moving', '강원 춘천시', '가축 운반차량', 37.87200, 127.73900, 68],
  ['55거 7710', 'alert', '충남 예산군', '사료 운반차량', 36.68100, 126.84400, 76],
  ['27더 7240', 'moving', '경기 파주시', '가축 운반차량', 37.76200, 126.78200, 56],
  ['71어 8813', 'moving', '경남 창원시', '사료 운반차량', 35.23400, 128.65700, 44],
]

// 속도 그래프와 현재 속도는 같은 차량 데이터에서 읽습니다. 미수신 차량에는 그래프 자료가 없습니다.
const speedPattern = [
  -23, -18, -11, -8, -16, -12, -15, -17, -19, -8, -2, -7, -3, 5, 1, -3, 4, 7, 1, -4, 0,
]
export const GPS_VEHICLES = samples.map(([plate, status, region, purpose, latitude, longitude, speed], index) => ({
  id: 'gps-demo-' + (index + 1),
  plate,
  status,
  region,
  purpose,
  latitude,
  longitude,
  speed,
  routeFrom: '충남 예산군',
  routeTo: region,
  startedAt: '2026.12.10 11:30:00',
  receivedAt: status === 'offline' ? '2026.12.10 12:14:05' : '2026.12.10 14:30:22',
  disinfectionSite: index === 0 ? '충남 거점소독시설 (2026.12.10 09:52)' : '',
  entrySite: index === 0 ? '홍성 축산농장 (2026.12.10 10:42)' : '',
  certificate: index === 0 ? '20261210-001284' : '',
  speeds:
    speed === null
      ? []
      : speedPattern.map((offset, point) =>
          Math.max(
            0,
            speed + offset - (speed > 0 && index > 0 && point % 4 === 0 && point < 20 ? index : 0),
          ),
        ),
}))
