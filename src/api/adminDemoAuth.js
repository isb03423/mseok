// F-26에는 인증 API가 아직 정의되지 않았으므로, 시연용 계정은 화면과 분리해 관리합니다.
// 기본 계정과 자동 입력 버튼이 같은 값을 쓰도록 시연용 아이디·비밀번호를 한 곳에 둡니다.
export const ADMIN_DEMO_LOGINS = [
  { id: 'admin001', password: 'Admin123!', label: '관리자 테스트 계정' },
  { id: 'hub001', password: 'Hub123!', label: '거점소독시설 관리자 테스트 계정' },
]

export function createAdminDemoAuth() {
  // F-26 인증 계약은 상세 설계 단계입니다. 이 화면은 역할과 소속을 확인하는 모의 흐름을 사용합니다.
  // 시연 계정을 아이디로 찾을 수 있도록 Map에 저장합니다. 가입·비밀번호 변경은 새로고침하면 초기화됩니다.
  const accounts = new Map([
    [
      ADMIN_DEMO_LOGINS[0].id,
      {
        id: ADMIN_DEMO_LOGINS[0].id,
        password: ADMIN_DEMO_LOGINS[0].password,
        role: '정부 관리자',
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
        role: '거점소독시설 관리자',
        organization: '테스트 거점소독시설',
        name: '테스트 거점 관리자',
        phone: '01000000001',
      },
    ],
  ])

  // 화면에는 계정 정보만 보내고 비밀번호는 시연 데이터 안에서만 비교합니다.
  function profile({ id, role, organization, name }) {
    return { id, role, organization, name }
  }

  // 중복확인과 가입 모두 같은 시연 계정 목록에서 아이디를 찾습니다.
  function isIdTaken(id) {
    return accounts.has(id)
  }

  return {
    isIdTaken,
    // 일치하는 계정이 없으면 null을 반환합니다. 로그인 화면은 이 값을 보고 오류를 표시합니다.
    signIn(id, password) {
      const account = accounts.get(id)
      return account && account.password === password ? profile(account) : null
    },
    // 이름·소속·전화번호·역할을 함께 확인하고, 재설정에서는 입력한 아이디도 비교합니다.
    findAccount({ id, role, organization, name, phone }) {
      const account = [...accounts.values()].find(
        (entry) =>
          entry.role === role &&
          entry.organization === organization &&
          entry.name === name &&
          entry.phone === phone &&
          (id === undefined || entry.id === id),
      )
      return account ? profile(account) : null
    },
    // Map에 같은 아이디가 이미 있으면 등록하지 않고 false를 반환합니다.
    signUp(account) {
      if (isIdTaken(account.id)) return false
      accounts.set(account.id, account)
      return true
    },
    // 확인된 계정만 화면에서 이 함수를 호출합니다. 다음 로그인부터 새 비밀번호가 적용됩니다.
    changePassword(id, password) {
      accounts.get(id).password = password
    },
  }
}
