// 새로고침 시 URL에 메뉴를 노출하지 않고 직전 화면을 복원하기 위한 탭 저장 키입니다.
export const CONSOLE_MENU_KEY = 'mseok.console.menu';

// 첨부 API 목록에서 확인한 역할별 업무 경로입니다.
// API가 비어 있는 메뉴는 별도 경로가 명세에 없거나 후속 개발로 분류된 화면입니다.
// label은 화면에 표시할 글자, icon은 아이콘 이름, children은 펼칠 때 표시할 하위 메뉴입니다.
export const ADMIN_MENUS = [
  {
    label: '차량 관리',
    icon: 'truck',
    children: [
      { label: '차량 등록 정보 조회', api: 'GET /api/admin/vehicles' },
      { label: '차량 출입 이력 조회', api: 'GET /api/admin/visits' },
    ],
  },
  {
    label: 'GPS 이동 관제',
    icon: 'pin',
    children: [
      { label: '실시간 GPS 관제', api: 'GET /api/admin/gps/realtime' },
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
    label: '방역 이력 관리',
    icon: 'shield',
    children: [
      { label: '소독필증 조회', api: 'GET /api/admin/disinfection-certificates' },
      { label: '방역 미이행 탐지', api: 'GET /api/biosecurity-violations' },
    ],
  },
  { label: '방역통계', icon: 'chart', api: 'GET /api/admin/biosecurity-statistics' },
]

// 거점소독시설 계정용 메뉴입니다. api 필드는 명세에서 확인한 HTTP 메서드와 경로를 기록합니다.
export const HUB_MENUS = [
  { label: '차량 출입 이력 조회', icon: 'truck', api: 'GET /api/hub/visits' },
  { label: '번호판 인식·필증 작성', icon: 'scan', api: 'GET /api/hub/plate-recognitions' },
  {
    label: '소독필증 발급·조회',
    icon: 'document',
    api: 'POST /api/hub/visits/{visitId}/disinfection-completion',
  },
  { label: '방역 미이행 탐지', icon: 'shield', api: 'GET /api/biosecurity-violations' },
  {
    label: '소독설비 관리',
    icon: 'chart',
    children: [
      { label: '소독설비 모니터링', api: 'GET /api/hub/equipments/monitoring' },
      { label: '소독설비 예지보전' },
    ],
  },
]
