<script setup>
import { computed, defineAsyncComponent, nextTick, ref, shallowRef } from 'vue'
import { HUB_OVERVIEW_ALERTS } from '../api/hubOverviewDemo.js'
import { ADMIN_MENUS, HUB_MENUS } from '../api/consoleMenus.js'
import AdminConsoleHeader from '../components/AdminConsoleHeader.vue'
import AdminConsoleSidebar from '../components/AdminConsoleSidebar.vue'
// 통합 관리자 종합현황도 콘솔 안에서 열리는 화면이므로 views에서 가져옵니다.
import AdminOverviewView from '../views/AdminOverviewView.vue'
// 거점 종합현황은 콘솔 레이아웃 안에서 열리는 화면이며, 화면 코드는 views에 둡니다.
import HubOverviewView from '../views/HubOverviewView.vue'
import AdminVehicleRegistration from '../components/AdminVehicleRegistration.vue'
import AdminVehicleVisits from '../components/AdminVehicleVisits.vue'
import AdminGpsMonitoring from '../views/AdminGpsMonitoring.vue'
import AdminVehicleTracksView from '../views/AdminVehicleTracksView.vue'
import AdminDisinfectionFacilitiesView from '../views/AdminDisinfectionFacilitiesView.vue'
import AdminCheckpointsView from '../views/AdminCheckpointsView.vue'
import AdminCertificatesView from '../views/AdminCertificatesView.vue'
import AdminViolationsView from '../views/AdminViolationsView.vue'
import HubPlateRecognitionView from '../views/HubPlateRecognitionView.vue'
import HubCertificateIssueView from '../views/HubCertificateIssueView.vue'
import HubDetectionsView from '../views/HubDetectionsView.vue'

// 차트 라이브러리는 방역통계 메뉴를 열 때 불러옵니다.
const AdminBiosecurityStatsView = defineAsyncComponent(
  () => import('../views/AdminBiosecurityStatsView.vue'),
)

// 로그인 화면이 전달한 계정으로 역할을 구분합니다. 자식이 보낸 로그아웃 이벤트는 로그인 화면에 전달합니다.
const props = defineProps({ account: { type: Object, required: true } })
const emit = defineEmits(['logout'])
const isHub = computed(() => props.account.role === '거점소독시설 관리자')
const groups = computed(() => (isHub.value ? HUB_MENUS : ADMIN_MENUS))
const roleLabel = computed(() => (isHub.value ? '거점소독시설 관리자' : '관리자'))

// shallowRef는 선택한 메뉴 객체를 그대로 보관합니다. 사이드바는 같은 객체인지 비교해 선택 표시를 합니다.
const overview = { label: '종합현황' }
const selected = shallowRef(overview)
const heading = ref(null)
// 로그인한 역할에 따라 같은 종합현황 메뉴에서 서로 다른 본문을 표시합니다.
const showOverview = computed(() => selected.value === overview)
const showHubOverview = computed(() => isHub.value && showOverview.value)
// 두 역할의 차량 등록 메뉴는 같은 화면을 엽니다. 전국 집계 표시 여부는 역할에 따라 따로 전달합니다.
const showVehicleRegistration = computed(() => selected.value.label === '차량 등록 정보 확인')

// 업무 API 경로는 역할마다 다르지만, 두 출입 이력 메뉴는 같은 시연 화면을 사용합니다.
const showVehicleVisits = computed(() => selected.value.label === '차량 출입 이력 조회')

// 명세의 차량별 이동 경로 조회는 별도 메뉴이므로 실시간 관제는 해당 메뉴 이름으로만 연결합니다.
const showGpsMonitoring = computed(() => !isHub.value && selected.value.label === '실시간 GPS 관제')

// 이동 경로 조회는 명세에 있는 차량별 경로 조회 메뉴에서만 엽니다.
const showVehicleTracks = computed(
  () => !isHub.value && selected.value.api === 'GET /api/v1/admin/vehicles/{vehicleId}/gps-tracks',
)

// 시설 목록 API는 통제초소 현황과 공유하므로, 관리자 메뉴 이름도 확인해 거점 화면만 표시합니다.
const showDisinfectionFacilities = computed(
  () => !isHub.value && selected.value.label === '거점 소독시설 현황',
)

// 목록 API가 거점소독시설과 같아도 메뉴명이 통제초소 현황일 때만 초소 데이터를 표시합니다.
const showCheckpoints = computed(() => !isHub.value && selected.value.label === '통제초소 현황')

// 통합 관리자의 조회 메뉴를 거점의 발급·조회 메뉴와 구분합니다.
const showAdminCertificates = computed(
  () => !isHub.value && selected.value.label === '소독필증 조회',
)

// 방역 미이행 API 경로는 거점 메뉴와 공유합니다. 이번 시안은 통합 관리자 계정에만 적용합니다.
const showAdminViolations = computed(
  () => !isHub.value && selected.value.api === 'GET /api/v1/biosecurity-violations',
)

// 방역통계 API 메뉴를 선택한 통합 관리자에게 통계 화면을 보여 줍니다.
const showBiosecurityStats = computed(
  () => !isHub.value && selected.value.api === 'GET /api/v1/admin/biosecurity-statistics',
)

// 번호판 인식은 담당 시설의 인식 기록을 보는 거점 관리자 업무 화면입니다.
const showHubPlateRecognition = computed(
  () => isHub.value && selected.value.api === 'GET /api/v1/hub/plate-events',
)

// 거점 전용 발급·조회 메뉴에만 미리보기와 발급 작업을 연결합니다.
const showHubCertificateIssue = computed(
  () => isHub.value && selected.value.label === '소독필증 발급·조회',
)

// 같은 방역 미이행 조회 경로라도 거점 계정에는 시설 관제와 조치 화면을 보여 줍니다.
const showHubDetections = computed(
  () => isHub.value && selected.value.api === 'GET /api/v1/biosecurity-violations',
)

// 관리자 알림과 거점 알림을 구분해 공유 헤더에 전달합니다.
const adminAlerts = [
  { text: '방역 미이행 의심 차량 6건 발생', time: '14:26', severity: 'urgent', unread: true },
  { text: '거점소독시설 보령 점검 필요', time: '13:50', severity: 'warning', unread: true },
  {
    text: '예산 통제초소 통신 지연 (GPS 수신율 저하)',
    time: '11:12',
    severity: 'warning',
    unread: true,
  },
  { text: '일일 방역 통계 보고서 생성 완료', time: '09:00', severity: 'info', unread: false },
]

// 헤더 버튼과 사이드바가 함께 사용하는 상태이므로 부모 레이아웃에서 관리합니다.
const sidebarOpen = ref(false)
const popover = ref('')

function closeOverlays() {
  sidebarOpen.value = false
  popover.value = ''
}

// 선택한 업무 화면을 표시하고, 렌더링이 끝나면 해당 제목으로 키보드 포커스를 옮깁니다.
async function openPage(page) {
  selected.value = page
  closeOverlays()
  await nextTick()
  heading.value?.focus()
}

// 상세보기 버튼도 기존 사이드바 메뉴를 사용해, 같은 항목이 선택된 상태를 유지합니다.
function openOverviewSection(label) {
  const page = groups.value
    .flatMap((group) => group.children ?? [group])
    .find((item) => item.label === label)
  if (page) openPage(page)
}

// 같은 버튼을 한 번 더 누르면 닫히고, 다른 버튼을 누르면 해당 팝업으로 바뀝니다.
function togglePopover(name) {
  popover.value = popover.value === name ? '' : name
}
</script>

<template>
  <div class="ops-console" @keydown.esc="closeOverlays">
    <!-- props는 자식에 표시할 값을 주고, @로 연결한 이벤트는 자식에서 발생한 조작을 처리합니다. -->
    <AdminConsoleSidebar
      :groups="groups"
      :overview="overview"
      :selected="selected"
      :sidebar-open="sidebarOpen"
      @select-page="openPage"
      @logout="emit('logout')"
    />

    <div class="ops-workspace">
      <AdminConsoleHeader
        :account="account"
        :role-label="roleLabel"
        :sidebar-open="sidebarOpen"
        :popover="popover"
        :alerts="isHub ? HUB_OVERVIEW_ALERTS : adminAlerts"
        @toggle-sidebar="sidebarOpen = !sidebarOpen"
        @toggle-popover="togglePopover"
        @logout="emit('logout')"
      />

      <!-- 헤더와 사이드바는 공유하고, 현재 메뉴와 계정에 따라 본문만 교체합니다. -->
      <main
        class="ops-main"
        :class="{
          'ops-main--overview': showOverview,
          'ops-main--vehicles':
            showVehicleRegistration ||
            showVehicleVisits ||
            showGpsMonitoring ||
            showVehicleTracks ||
            showDisinfectionFacilities ||
            showCheckpoints ||
            showAdminCertificates ||
            showAdminViolations ||
            showBiosecurityStats ||
            showHubPlateRecognition ||
            showHubCertificateIssue ||
            showHubDetections,
        }"
      >
        <h1 ref="heading" tabindex="-1">
          {{
            showDisinfectionFacilities
              ? '거점소독시설 현황'
              : showHubPlateRecognition
                ? '번호판 자동 인식'
                : selected.label
          }}
        </h1>
        <!-- 두 종합현황의 설명을 공통 제목 바로 아래에 배치합니다. -->
        <p v-if="showOverview" class="overview-intro">
          <template v-if="showHubOverview">
            거점소독시설의 차량 출입, 방역 이행 및 설비 운영 현황을 한눈에 확인합니다.
          </template>
          <template v-else>
            전국 축산관계차량의 등록·이동·소독 이력과 거점소독시설 운영, 방역 이행 현황을 한눈에
            확인합니다.
          </template>
        </p>
        <HubOverviewView v-if="showHubOverview" @open-section="openOverviewSection" />
        <AdminOverviewView v-else-if="showOverview" @open-section="openOverviewSection" />
        <AdminVehicleRegistration v-else-if="showVehicleRegistration" :show-summary="!isHub" />
        <AdminVehicleVisits v-else-if="showVehicleVisits" :show-summary="!isHub" />
        <AdminGpsMonitoring v-else-if="showGpsMonitoring" />
        <AdminVehicleTracksView v-else-if="showVehicleTracks" />
        <AdminDisinfectionFacilitiesView v-else-if="showDisinfectionFacilities" />
        <AdminCheckpointsView v-else-if="showCheckpoints" />
        <AdminCertificatesView v-else-if="showAdminCertificates" />
        <AdminViolationsView v-else-if="showAdminViolations" />
        <AdminBiosecurityStatsView v-else-if="showBiosecurityStats" />
        <!-- 로그인한 계정의 소속 시설을 필증 작성 화면으로 전달합니다. -->
        <HubPlateRecognitionView v-else-if="showHubPlateRecognition" :facility="account.organization" />
        <HubCertificateIssueView v-else-if="showHubCertificateIssue" />
        <HubDetectionsView v-else-if="showHubDetections" :actor="account.name" />
        <p v-else-if="selected !== overview">
          {{
            selected.api
              ? '업무 화면과 API 연동을 준비 중입니다.'
              : '이 업무 화면은 상세 설계 후 제공됩니다.'
          }}
        </p>
      </main>
    </div>
  </div>
</template>
