// 모의 개발 모드에서는 서버 없이 역할별 기본 계정으로 로그인할 수 있습니다.
// 기본 계정과 자동 입력 버튼이 같은 값을 쓰도록 시연용 아이디·비밀번호를 한 곳에 둡니다.
export const ADMIN_DEMO_LOGINS = [
  { id: 'admin001', password: 'Admin123!', label: '관리자 테스트 계정' },
  { id: 'hub001', password: 'Hub123!', label: '거점소독시설 관리자 테스트 계정' },
]

export const ADMIN_ACCOUNT_ROLES = {
  CONTROL_ADMIN: '관리자',
  HUB_ADMIN: '거점소독시설 관리자',
}

export const DEMO_LIVESTOCK_FACILITIES = [
  { facilityId: 9001, facilityName: '테스트 축산관계시설 1', region: '충청남도' },
  { facilityId: 9002, facilityName: '테스트 축산관계시설 2', region: '경기도' },
]

export function createAdminDemoAuth() {
  // 축산관계시설 관리자는 아이디가 없어 관리자 계정과 따로 보관합니다.
  const livestockManagers = new Map()
  const facilityName = (facilityId) => {
    const facility = DEMO_LIVESTOCK_FACILITIES.find((item) => item.facilityId === facilityId)
    if (!facility) throw new Error('활성 축산관계시설을 선택해 주세요.')
    return facility.facilityName
  }

  // 시연 계정을 아이디로 찾을 수 있도록 Map에 저장합니다. 비밀번호 변경은 새로고침하면 초기화됩니다.
  const accounts = new Map([
    [
      ADMIN_DEMO_LOGINS[0].id,
      {
        id: ADMIN_DEMO_LOGINS[0].id,
        password: ADMIN_DEMO_LOGINS[0].password,
        role: 'CONTROL_ADMIN',
        organization: '테스트 시청',
        name: '테스트 관리자',
        phone: '01000000000',
      },
    ],
    [
      ADMIN_DEMO_LOGINS[1].id,
      {
        id: ADMIN_DEMO_LOGINS[1].id,
        password: ADMIN_DEMO_LOGINS[1].password,
        role: 'HUB_ADMIN',
        organization: '테스트 거점소독시설',
        facilityRegion: '충청남도 예산군',
        name: '테스트 거점 관리자',
        phone: '01000000001',
      },
    ],
  ])

  // 화면에는 계정 정보만 보내고 비밀번호는 시연 데이터 안에서만 비교합니다.
  function profile({ id, role, organization, name, phone, facilityRegion }) {
    return { id, role, organization, name, phone, facilityRegion }
  }

  // 사용자 목록과 권한 변경은 관리자 역할로 로그인한 시연 계정만 수행합니다.
  function requireAdmin(actorId) {
    if (accounts.get(actorId)?.role !== 'CONTROL_ADMIN') {
      throw new Error('사용자 관리 권한이 없습니다.')
    }
  }

  return {
    listLivestockManagers(actorId) {
      requireAdmin(actorId)
      return [...livestockManagers.values()].map((manager) => ({ ...manager }))
    },
    livestockFacilities(actorId) {
      requireAdmin(actorId)
      return DEMO_LIVESTOCK_FACILITIES
    },
    createLivestockManager(actorId, { userName, phone, facilityId }) {
      requireAdmin(actorId)
      if ([...livestockManagers.values()].some((manager) => manager.phone === phone)) {
        throw new Error('이미 등록된 휴대전화 번호입니다.')
      }
      const manager = { userId: livestockManagers.size + 1, userName, phone, facilityId,
        facilityName: facilityName(facilityId), active: true }
      livestockManagers.set(manager.userId, manager)
      return { ...manager }
    },
    updateLivestockManager(actorId, userId, { facilityId, active }) {
      requireAdmin(actorId)
      const manager = livestockManagers.get(userId)
      if (!manager) throw new Error('등록된 관리자를 찾을 수 없습니다.')
      if (facilityId != null) Object.assign(manager, { facilityName: facilityName(facilityId), facilityId })
      if (active != null) manager.active = active
      return { ...manager }
    },
    listUsers(actorId) {
      requireAdmin(actorId)
      return [...accounts.values()].map(profile)
    },
    createUser(actorId, { id, name, phone, organization, role, password }) {
      requireAdmin(actorId)
      if (accounts.has(id)) throw new Error('이미 등록된 아이디입니다.')
      if (!Object.hasOwn(ADMIN_ACCOUNT_ROLES, role)) throw new Error('관리 권한을 선택해 주세요.')
      const account = { id, name, phone, organization, role, password }
      accounts.set(id, account)
      return profile(account)
    },
    changeUserRole(actorId, id, role, organization) {
      requireAdmin(actorId)
      if (id === actorId) throw new Error('현재 로그인한 계정의 권한은 이 화면에서 변경할 수 없습니다.')
      const account = accounts.get(id)
      if (!account) throw new Error('등록된 사용자를 찾을 수 없습니다.')
      if (!Object.hasOwn(ADMIN_ACCOUNT_ROLES, role)) throw new Error('관리 권한을 선택해 주세요.')
      account.role = role
      // 권한 변경 화면에서 담당 시설을 다시 선택한 경우 소속도 함께 갱신합니다.
      if (role === 'HUB_ADMIN' && organization) account.organization = organization
      return profile(account)
    },
    // 일치하는 계정이 없으면 null을 반환합니다. 로그인 화면은 이 값을 보고 오류를 표시합니다.
    signIn(id, password) {
      const account = accounts.get(id)
      return account && account.password === password ? profile(account) : null
    },
    // 시연 본인인증 후 입력한 아이디로 테스트 계정을 확인합니다.
    findAccount(id) {
      const account = accounts.get(id)
      return account ? profile(account) : null
    },
    // 로그인한 시연 계정의 이름, 전화번호와 비밀번호를 함께 갱신합니다.
    updateProfile(id, { name, phone, password }) {
      const account = accounts.get(id)
      Object.assign(account, { name, phone })
      if (password) account.password = password
      return profile(account)
    },
    // 확인된 계정만 화면에서 이 함수를 호출합니다. 다음 로그인부터 새 비밀번호가 적용됩니다.
    changePassword(id, password) {
      accounts.get(id).password = password
    },
  }
}
