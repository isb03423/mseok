// API-11은 소독 완료 저장과 필증 발급을 함께 처리합니다. 아래 자료는 연동 전 시연용 방문 기록입니다.
export const HUB_ISSUING_FACILITY = '홍성 거점소독시설'
export const HUB_CERTIFICATE_TOTALS = { disinfected: 284, issued: 284, valid: 11842, expiring: 68 }

// 차량번호는 합성 값입니다. 번호의 끝자리는 방문마다 달라 같은 필증이 중복 발급되는 것을 방지하는 데 사용합니다.
const visits = [
  ['83다 9012', '가축 운반', '14:28', 284],
  ['92바 3456', '사료 운반', '14:10', 283],
  ['91나 5678', '분뇨 운반', '13:47', 282],
  ['85바 7789', '가축 운반', '13:26', 281],
  ['77가 2468', '사료 운반', '13:02', 280],
  ['34나 9011', '가축 운반', '12:45', 279],
  ['12가 3344', '사료 운반', '12:18', 278],
  ['56버 6677', '분뇨 운반', '11:53', 277],
  ['90보 7788', '가축 운반', '11:37', 276],
  ['11아 9900', '사료 운반', '11:21', 275],
  ['62나 1184', '가축 운반', '10:54', 274, 'ready'],
  ['48나 7162', '가축 운반', '10:40', 273, 'pending'],
  ['19러 4507', '사료 운반', '09:42', 272],
]

// 성명과 연락처는 가림표 없이 표시할 수 있도록 합성한 시연 자료입니다.
const demoDrivers = [
  { name: '김시운', phone: '010-0000-0000', origin: '예산군' },
  { name: '이시전', phone: '010-0000-0001', origin: '청양군' },
  { name: '박시자', phone: '010-0000-0002', origin: '보령시' },
]

export function demoCertificateNumber(row) {
  return 'HSD-' + row.date.replaceAll('-', '') + '-' + String(row.sequence).padStart(4, '0')
}

// 시연용 필증은 소독일부터 7일 후 만료되며, UTC 날짜 계산으로 실행 환경의 시간대 차이를 피합니다.
export function demoCertificateExpiryDate(date) {
  const expires = new Date(date + 'T00:00:00Z')
  expires.setUTCDate(expires.getUTCDate() + 7)
  return expires.toISOString().slice(0, 10)
}

export function createHubDemoCertificateRows() {
  // 화면을 다시 열면 새 시연 목록을 반환합니다. 한 화면에서 발급해도 원본 자료는 바뀌지 않습니다.
  return visits.map(([plate, purpose, time, sequence, status = 'issued'], index) => {
    const driver = demoDrivers[index % demoDrivers.length]
    const row = {
      id: 'hub-visit-' + sequence,
      plate,
      purpose,
      driverName: driver.name,
      driverPhone: driver.phone,
      vehicleRoute: driver.origin + ' → 홍성군',
      disinfectionRegion: '홍성군',
      treatment: '차량 내외부 분무소독',
      time,
      sequence,
      date: '2026-12-10',
      completed: status !== 'pending',
      certificate: '',
    }
    if (status === 'issued') row.certificate = demoCertificateNumber(row)
    return row
  })
}
