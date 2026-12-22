// 새로고침 시 URL에 메뉴를 노출하지 않고 직전 화면을 복원하기 위한 탭 저장 키입니다.
export const CONSOLE_MENU_KEY = 'mseok.console.menu';

// 첨부 API 목록에서 확인한 역할별 업무 경로입니다.
// label은 화면에 표시할 글자, icon은 아이콘 이름, children은 항상 표시하는 하위 메뉴입니다.
export const ADMIN_MENUS = [
  { label: '사용자 관리', icon: 'users' },
  {
    label: '차량 관리',
    icon: 'truck',
    children: [
      { label: '차량 등록 정보 조회', api: 'GET /api/admin/vehicles' },
      { label: '차량 출입 이력 조회', api: 'GET /api/admin/visits' },
      // 이동 경로 조회는 차량 관리에서 출입 이력 바로 아래에 제공합니다.
      { label: '차량 이동 경로 조회', api: 'GET /api/admin/vehicles/{vehicleId}/gps-tracks' },
    ],
  },
  {
    label: '방역시설 현황',
    icon: 'building',
    children: [
      { label: '거점 소독시설 현황', api: 'GET /api/admin/facilities' },
      { label: '통제초소 현황', api: 'GET /api/admin/facilities' },
    ],
  },
  {
    label: '방역 미이행 탐지',
    icon: 'shield',
    api: 'GET /api/biosecurity-violations',
  },
  {
    label: '방역통계',
    icon: 'chart',
    api: 'GET /api/admin/biosecurity-statistics',
  },
]

// 거점소독시설 계정용 메뉴입니다. api 필드는 명세에서 확인한 HTTP 메서드와 경로를 기록합니다.
export const HUB_MENUS = [
  // 현장 필증 작성 업무를 출입 이력 조회보다 먼저 표시합니다.
  { label: '번호판 인식·필증 작성', icon: 'scan', api: 'GET /api/hub/plate-events' },
  { label: '차량 출입 이력 조회', icon: 'truck', api: 'GET /api/hub/visits' },
  // 농가 관리자 기능으로 재사용할 때까지 기존 메뉴 식별자와 API 경로를 보존합니다.
  { label: '방역 미이행 탐지', icon: 'shield', api: 'GET /api/biosecurity-violations', disabled: true },
]
