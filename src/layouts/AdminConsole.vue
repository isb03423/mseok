<script setup>
import { computed, defineAsyncComponent, h, nextTick, onMounted, onUnmounted, ref, shallowRef, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { HUB_OVERVIEW_ALERTS } from '../api/hubOverviewDemo.js'
import { ADMIN_MENUS, CONSOLE_MENU_KEY, HUB_MENUS } from '../api/consoleMenus.js'
import { isDemoMode } from '../api/client.js'
import { displayDateTime, getData, loadDashboard, loadNotifications, reviewLabels, timePart, vehicleTypes, violationLabels } from '../api/operations.js'
import { dailyChange } from '../utils/dailyChange.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import ApiQueryStatus from '../components/ApiQueryStatus.vue'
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

// 비동기 화면을 불러오는 동안에도 조회 화면과 같은 중앙 로딩 모달을 표시합니다.
const AsyncViewLoading = () => h(ApiQueryStatus, { pending: true });
// 차트 라이브러리는 방역통계 메뉴를 열 때 불러옵니다.
const AdminBiosecurityStatsView = defineAsyncComponent({
  loader: () => import('../views/AdminBiosecurityStatsView.vue'), loadingComponent: AsyncViewLoading,
});
const HubEquipmentMonitoringView = defineAsyncComponent({
  loader: () => import('../views/HubEquipmentMonitoringView.vue'), loadingComponent: AsyncViewLoading,
});

// 로그인 화면이 전달한 계정으로 역할을 구분합니다. 자식이 보낸 로그아웃 이벤트는 로그인 화면에 전달합니다.
const props = defineProps({ account: { type: Object, required: true } })
const emit = defineEmits(['logout'])
const demoMode = isDemoMode()
const isHub = computed(() => ['HUB_ADMIN', '거점소독시설 관리자'].includes(props.account.role))
const groups = computed(() => (isHub.value ? HUB_MENUS : ADMIN_MENUS))
const roleLabel = computed(() => (isHub.value ? '거점소독시설 관리자' : '관리자'))

// shallowRef는 선택한 메뉴 객체를 그대로 보관합니다. 사이드바는 같은 객체인지 비교해 선택 표시를 합니다.
const overview = { label: '종합현황' }
const selected = shallowRef(overview)
const heading = ref(null)
// 로그인한 역할에 따라 같은 종합현황 메뉴에서 서로 다른 본문을 표시합니다.
const showOverview = computed(() => selected.value === overview)
const showHubOverview = computed(() => isHub.value && showOverview.value)

// 종합현황을 열 때 계정 역할이 정한 API를 호출하고, 알림은 업무 메뉴와 관계없이 공유합니다.
const dashboard = useApiQuery(() => !demoMode && showOverview.value, (_, signal) =>
  loadDashboard(isHub.value, {}, signal),
)
const notifications = useApiQuery(() => !demoMode, (_, signal) => loadNotifications({ size: 10 }, signal))
// 기존 설비 표는 담당 시설의 실제 설비명과 최신 센서 측정값을 사용합니다.
const equipment = useApiQuery(() => !demoMode && showHubOverview.value, (_, signal) =>
  getData('/hub/equipments/monitoring', {}, signal),
)
const EMPTY_HUB_DASHBOARD = {
  certificates: 0,
  suspectCount: 0,
  changes: {
    entries: '전일 대비 —',
    certificates: '전일 대비 —',
    compliance: '전일 대비 —',
    suspects: '전일 대비 —',
  },
  processing: [
    { label: '소독 이행', count: 0, color: 'normal', compliant: true },
    { label: '확인 필요', count: 0, color: 'retry' },
    { label: '소독 미이행', count: 0, color: 'failed' },
  ],
  hourly: [],
  equipment: [],
  recent: [],
  suspects: [],
};
const hubDashboard = computed(() => {
  if (!dashboard.data.value || !isHub.value) return !demoMode && isHub.value ? EMPTY_HUB_DASHBOARD : undefined
  const { kpi, dailyProcessingBreakdown: counts, hourlyTrend,
    recentDisinfections, recentViolations } = dashboard.data.value
  const signed = (value, unit) => (value > 0 ? '+' : '') + value + unit
  return {
    certificates: kpi.todayCertificates,
    suspectCount: kpi.suspectedCount,
    changes: {
      entries: dailyChange(kpi.todayEntries, kpi.entriesDiff, '대'),
      certificates: dailyChange(kpi.todayCertificates, kpi.certificatesDiff, '건'),
      compliance: `${kpi.complianceRateDiff > 0 ? '▲ ' : kpi.complianceRateDiff < 0 ? '▼ ' : ''}전일 대비 ${signed(kpi.complianceRateDiff, '%p')}`,
      suspects: dailyChange(kpi.suspectedCount, kpi.suspectedDiff, '건'),
    },
    processing: [
      { label: '소독 이행', count: counts.fulfilledCount, color: 'normal', compliant: true },
      { label: '확인 필요', count: counts.needsCheckCount, color: 'retry' },
      { label: '소독 미이행', count: counts.unfulfilledCount, color: 'failed' },
    ],
    hourly: hourlyTrend.map(({ hour, entryCount }) => ({ hour: hour + '시', count: entryCount })),
    equipment: equipment.data.value?.equipments.map((item) => ({
      id: item.equipmentId,
      name: item.name,
      icon: 'sensor',
      status: ({ NORMAL: '정상', WARNING: '주의', FAULT: '고장', STOPPED: '정지' })[item.currentStatus] ?? '미수신',
      metric: [
        item.sprayPressureMpa != null && `압력 ${item.sprayPressureMpa} MPa`,
        item.sprayFlowLpm != null && `살포량 ${item.sprayFlowLpm} L/min`,
        item.chemicalRemainPct != null && `소독약 ${item.chemicalRemainPct}%`,
        item.waterTempC != null && `온도 ${item.waterTempC} °C`,
      ].filter(Boolean).join(' · ') || '—',
    })) ?? [],
    recent: recentDisinfections.map((item) => ({
      id: item.disinfectionId, plate: item.plateNumber, time: displayDateTime(item.completedAt),
      kind: vehicleTypes[item.vehicleType] ?? item.vehicleType ?? '—', status: '소독 완료',
      certificate: item.certificateNo ?? '미발급',
    })),
    suspects: recentViolations.map((item) => ({
      id: item.violationId, plate: item.plateNumber ?? '—', time: displayDateTime(item.detectedAt),
      reason: violationLabels[item.violationType] ?? item.violationType ?? '—',
      status: reviewLabels[item.reviewStatus] ?? '확인 필요', tone: item.reviewStatus === 'DONE' ? 'normal' : 'retry',
    })),
  }
})
// 차량 등록 정보 조회는 통합 관리자 메뉴에서만 엽니다.
const showVehicleRegistration = computed(() => !isHub.value && selected.value.label === '차량 등록 정보 조회')

// 업무 API 경로는 역할마다 다르지만, 두 출입 이력 메뉴는 같은 시연 화면을 사용합니다.
const showVehicleVisits = computed(() => selected.value.label === '차량 출입 이력 조회')

// 명세의 차량별 이동 경로 조회는 별도 메뉴이므로 실시간 관제는 해당 메뉴 이름으로만 연결합니다.
const showGpsMonitoring = computed(() => !isHub.value && selected.value.label === '실시간 GPS 관제')

// 이동 경로 조회는 명세에 있는 차량별 경로 조회 메뉴에서만 엽니다.
const showVehicleTracks = computed(
  () => !isHub.value && selected.value.api === 'GET /api/admin/vehicles/{vehicleId}/gps-tracks',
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
  () => !isHub.value && selected.value.api === 'GET /api/biosecurity-violations',
)

// 방역통계 API 메뉴를 선택한 통합 관리자에게 통계 화면을 보여 줍니다.
const showBiosecurityStats = computed(
  () => !isHub.value && selected.value.api === 'GET /api/admin/biosecurity-statistics',
)

// 번호판 인식은 담당 시설의 인식 기록을 보는 거점 관리자 업무 화면입니다.
const showHubPlateRecognition = computed(
  () => isHub.value && selected.value.api === 'GET /api/hub/plate-recognitions',
)

// 거점 전용 발급·조회 메뉴에만 미리보기와 발급 작업을 연결합니다.
const showHubCertificateIssue = computed(
  () => isHub.value && selected.value.label === '소독필증 발급·조회',
)

// 같은 방역 미이행 조회 경로라도 거점 계정에는 시설 관제와 조치 화면을 보여 줍니다.
const showHubDetections = computed(
  () => isHub.value && selected.value.api === 'GET /api/biosecurity-violations',
)
const showEquipment = computed(() => isHub.value && selected.value.label === '소독설비 모니터링')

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
const alerts = computed(() => {
  if (demoMode) return isHub.value ? HUB_OVERVIEW_ALERTS : adminAlerts
  return notifications.data.value?.items.map((item) => ({
    id: item.notificationId,
    text: item.title,
    time: timePart(item.createdAt),
    severity: ({ CRITICAL: 'urgent', URGENT: 'urgent', WARNING: 'warning' })[item.severity] ?? 'info',
    unread: !item.isRead,
  })) ?? []
})

// 헤더 버튼과 사이드바가 함께 사용하는 상태이므로 부모 레이아웃에서 관리합니다.
const sidebarOpen = ref(false);
const popover = ref('');
const route = useRoute();
const router = useRouter();
const previousTitle = typeof document !== 'undefined' ? document.title : '';

const pageTitle = computed(() =>
    showDisinfectionFacilities.value
        ? '거점소독시설 현황'
        : showHubPlateRecognition.value
          ? '번호판 인식·필증 작성'
          : selected.value.label,
);

function findMenuByLabel(label) {
    if (!label || label === overview.label) return overview;
    return groups.value.flatMap((group) => group.children ?? [group]).find((item) => item.label === label);
}

// 현재 열린 업무 화면 이름을 브라우저 탭 제목에 반영합니다.
watch(
    pageTitle,
    (title) => {
        if (typeof document !== 'undefined') document.title = `${title} · BIONEX`;
    },
    { immediate: true, flush: 'post' },
);

// 새로고침 시 sessionStorage에 저장한 직전 메뉴를 복원하고, 주소에 남은 menu 쿼리는 정리합니다.
onMounted(() => {
    if (typeof sessionStorage !== 'undefined') {
        const savedMenu = sessionStorage.getItem(CONSOLE_MENU_KEY);
        const target = savedMenu ? findMenuByLabel(savedMenu) : null;
        if (target) selected.value = target;
        else if (savedMenu) sessionStorage.removeItem(CONSOLE_MENU_KEY);
    }
    if (router && route && 'menu' in route.query) {
        const nextQuery = { ...route.query };
        delete nextQuery.menu;
        router.replace({ query: nextQuery }).catch(() => undefined);
    }
});

onUnmounted(() => {
    if (typeof document !== 'undefined' && previousTitle) document.title = previousTitle;
});

function closeOverlays() {
    sidebarOpen.value = false;
    popover.value = '';
}

// 선택한 업무 화면을 표시하고 탭 세션에 기록합니다. URL에는 메뉴 쿼리를 노출하지 않습니다.
async function openPage(page) {
    selected.value = page;
    closeOverlays();
    if (typeof sessionStorage !== 'undefined') {
        if (page === overview) sessionStorage.removeItem(CONSOLE_MENU_KEY);
        else sessionStorage.setItem(CONSOLE_MENU_KEY, page.label);
    }
    await nextTick();
    heading.value?.focus();
}

// 상세보기 버튼도 기존 사이드바 메뉴를 사용해, 같은 항목이 선택된 상태를 유지합니다.
function openOverviewSection(label) {
    const page = findMenuByLabel(label);
    if (page) openPage(page);
}

// 헤더 알림을 클릭하면 알림 내용과 관련된 업무 화면으로 바로 이동합니다.
function openAlertTarget(alert) {
    const text = alert?.text ?? '';
    let label = overview.label;
    if (/통계|보고서/.test(text)) label = isHub.value ? overview.label : '방역통계';
    else if (/미이행|이행|의심|위반|방역/.test(text)) label = '방역 미이행 탐지';
    else if (/설비|센서|압력|온도|약제|고장|펌프/.test(text)) {
        label = isHub.value ? '소독설비 모니터링' : '거점 소독시설 현황';
    } else if (/초소|통신|GPS/i.test(text)) label = isHub.value ? overview.label : '통제초소 현황';
    else if (/거점|소독시설/.test(text)) label = isHub.value ? overview.label : '거점 소독시설 현황';
    else if (/필증/.test(text)) label = isHub.value ? '소독필증 발급·조회' : '소독필증 조회';
    openOverviewSection(label);
}

// 로그아웃 시 탭에 저장된 직전 메뉴를 지우고 로그인 화면으로 돌아갑니다.
function handleLogout() {
    if (typeof sessionStorage !== 'undefined') sessionStorage.removeItem(CONSOLE_MENU_KEY);
    emit('logout');
}

// 같은 버튼을 한 번 더 누르면 닫히고, 다른 버튼을 누르면 해당 팝업으로 바뀝니다.
function togglePopover(name) {
    popover.value = popover.value === name ? '' : name;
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
      @logout="handleLogout"
    />
    <!-- 모바일에서 열린 사이드바 바깥을 누르면 메뉴가 닫히도록 배경 막을 둡니다. -->
    <div v-if="sidebarOpen" class="ops-sidebar-backdrop" aria-hidden="true" @click="closeOverlays"></div>

    <div class="ops-workspace">
      <AdminConsoleHeader
        :account="account"
        :role-label="roleLabel"
        :sidebar-open="sidebarOpen"
        :popover="popover"
        :alerts="alerts"
        :server-unread-count="notifications.data.value?.unreadCount"
        :alerts-pending="notifications.pending.value"
        :alerts-error="notifications.error.value"
        @retry-alerts="notifications.retry"
        @select-alert="openAlertTarget"
        @toggle-sidebar="sidebarOpen = !sidebarOpen"
        @toggle-popover="togglePopover"
        @close-popover="popover = ''"
        @logout="handleLogout"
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
        <h1 ref="heading" tabindex="-1">{{ pageTitle }}</h1>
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
        <ApiQueryStatus
          v-if="showOverview && !demoMode"
          :pending="dashboard.pending.value"
          :error="dashboard.error.value"
          @retry="dashboard.retry"
        />
        <HubOverviewView
          v-if="showHubOverview && (demoMode || dashboard.data.value || dashboard.pending.value)"
          :data="hubDashboard"
          :loading="!demoMode && !dashboard.data.value"
          :equipment-query="equipment"
          @open-section="openOverviewSection"
        />
        <AdminOverviewView
          v-else-if="showOverview && (demoMode || dashboard.data.value || dashboard.pending.value)"
          :data="dashboard.data.value"
          :loading="!demoMode && !dashboard.data.value"
          @open-section="openOverviewSection"
        />
        <AdminVehicleRegistration v-else-if="showVehicleRegistration" />
        <AdminVehicleVisits v-else-if="showVehicleVisits" :show-summary="!isHub" />
        <AdminGpsMonitoring v-else-if="showGpsMonitoring" />
        <AdminVehicleTracksView v-else-if="showVehicleTracks" />
        <AdminDisinfectionFacilitiesView v-else-if="showDisinfectionFacilities" />
        <AdminCheckpointsView v-else-if="showCheckpoints" />
        <AdminCertificatesView v-else-if="showAdminCertificates" />
        <AdminViolationsView v-else-if="showAdminViolations" />
        <AdminBiosecurityStatsView v-else-if="showBiosecurityStats" />
        <!-- 로그인한 계정의 소속 시설을 필증 작성 화면으로 전달합니다. -->
        <HubPlateRecognitionView
          v-else-if="showHubPlateRecognition"
          :facility="account.organization || ''"
          :facility-id="account.facilityId"
        />
        <HubCertificateIssueView v-else-if="showHubCertificateIssue" />
        <HubDetectionsView v-else-if="showHubDetections" :actor="account.name" />
        <HubEquipmentMonitoringView v-else-if="showEquipment" />
        <section v-else-if="selected !== overview" class="vehicle-register__card ops-placeholder">
          <p>
            {{
              selected.api
                ? '업무 화면과 API 연동을 준비 중입니다.'
                : '이 업무 화면은 상세 설계 후 제공됩니다.'
            }}
          </p>
          <button type="button" class="gps-panel__button" @click="openPage(overview)">종합현황으로 돌아가기</button>
        </section>
      </main>
    </div>
  </div>
</template>
