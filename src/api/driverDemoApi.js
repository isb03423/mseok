// API-01~04의 메서드와 경로는 명세 초안 기준입니다.
// 데이터 형태는 화면 시연용입니다. 실제 서버의 JSON 필드가 확정되면 이 모듈에서 변환합니다.
const VEHICLES_PATH = '/api/v1/me/vehicles'
const CERTIFICATES_PATH = '/api/v1/me/disinfection-certificates'

// 경로와 유효기간을 포함한 필증 정보는 화면 확인용 합성 자료입니다.
const DEMO_PLATE = '12가 3456'
const RECORDS = [
  {
    id: '20261210-001',
    date: '2026.12.10. 14:53',
    month: '2026.12',
    city: '김포시',
    site: '김포 거점소독시설',
    route: '파주시 → 김포시',
    validUntil: '2026.12.17. 14:53',
  },
  {
    id: '20261110-001',
    date: '2026.11.10. 09:40',
    month: '2026.11',
    city: '홍성군',
    site: '홍성 거점소독시설',
    route: '예산군 → 홍성군',
    validUntil: '2026.11.17. 09:40',
  },
]

// 화면을 열 때 독립적인 시연 데이터를 만듭니다. 등록 신청은 이 인스턴스의 차량 목록에만 쌓입니다.
export function createDriverDemoApi() {
  const travelPlans = new Map()
  let nextPlanId = 1
  const vehicles = [
    { id: 'demo-vehicle-1', plate: DEMO_PLATE, type: '가축 운반차량', status: '등록 완료' },
  ]

  // 메서드와 경로를 보고 어떤 더미 결과를 돌려줄지 결정합니다. 네트워크 요청은 보내지 않습니다.
  function request(method, path, { plateNumber, vehicle } = {}) {
    // 번호가 있으면 중복 확인 결과를, 없으면 본인 차량 목록의 복사본을 돌려줍니다.
    if (method === 'GET' && path === VEHICLES_PATH) {
      if (plateNumber !== undefined) {
        // 저장된 번호와 입력 번호는 공백만 빼고 비교해 지역명과 앞자리 0을 구분합니다.
        const compact = plateNumber.replace(/\s/g, '')
        return { registered: vehicles.some((item) => item.plate.replace(/\s/g, '') === compact) }
      }
      return vehicles.map((item) => ({ ...item }))
    }
    // 신청 차량을 시연 목록에 추가합니다. 응답에는 새 차량 ID와 접수 상태를 담습니다.
    if (method === 'POST' && path === VEHICLES_PATH) {
      const item = {
        id: `demo-vehicle-${vehicles.length + 1}`,
        plate: vehicle.plateNumber,
        type: vehicle.type,
        status: '등록 신청 중',
      }
      vehicles.push(item)
      return { vehicleId: item.id, status: item.status }
    }
    // 필증 목록에는 날짜, 시설명과 상세 조회에 필요한 ID만 담습니다.
    if (method === 'GET' && path === CERTIFICATES_PATH) {
      return plateNumber === DEMO_PLATE
        ? RECORDS.map(({ id, date, month, site }) => ({ id, date, month, site }))
        : []
    }

    // 상세 데이터는 목록에서 선택한 필증 ID로 조회합니다.
    const record = RECORDS.find(
      (item) => path === `${CERTIFICATES_PATH}/${encodeURIComponent(item.id)}`,
    )
    if (method === 'GET' && record) {
      return {
        ...record,
        plate: DEMO_PLATE,
        type: '가축 운반차량',
        // 운전자 필증에 이름과 번호 전체를 표시하는 시연 값입니다.
        name: '김시석',
        phone: '010-0000-1234',
        treatment: '차량 내외부 분무소독',
      }
    }
    throw new Error('정의되지 않은 운전자 업무 요청입니다.')
  }

  // 화면은 아래 함수로 요청합니다. 공통 경로와 메서드는 여기에서 연결합니다.
  return {
    listTravelPlans: () => [...travelPlans.values()],
    startTravelPlan(vehicleId, payload) {
      const plan = { ...payload, planId: nextPlanId++, vehicleId, startedAt: new Date().toISOString() }
      travelPlans.set(vehicleId, plan)
      return plan
    },
    finishTravelPlan(vehicleId) { travelPlans.delete(vehicleId) },
    listVehicles: () => request('GET', VEHICLES_PATH),
    checkVehicle: (plateNumber) => request('GET', VEHICLES_PATH, { plateNumber }),
    registerVehicle: (vehicle) => request('POST', VEHICLES_PATH, { vehicle }),
    listCertificates: (plateNumber) => request('GET', CERTIFICATES_PATH, { plateNumber }),
    getCertificate: (id) => request('GET', `${CERTIFICATES_PATH}/${encodeURIComponent(id)}`),
  }
}
