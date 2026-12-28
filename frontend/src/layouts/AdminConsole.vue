<script setup>
import { computed, defineAsyncComponent, h, nextTick, onMounted, onUnmounted, ref, shallowRef, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { HUB_OVERVIEW_ALERTS } from '../api/hubOverviewDemo.js'
import { ADMIN_MENUS, CONSOLE_MENU_KEY, HUB_MENUS } from '../api/consoleMenus.js'
import { apiMessage, isDemoMode } from '../api/client.js'
import {
  displayAlertTime, displayDateTime, getData, loadDashboard, loadNotifications, markAllNotificationsRead,
  markNotificationRead, reviewLabels, vehicleTypes, violationLabels,
} from '../api/operations.js'
import { showToast } from '../utils/feedback.js'
import { dailyChange } from '../utils/dailyChange.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import { useNotificationStream } from '../composables/useNotificationStream.js'
import ApiQueryStatus from '../components/ApiQueryStatus.vue'
import AdminConsoleHeader from '../components/AdminConsoleHeader.vue'
import AdminConsoleSidebar from '../components/AdminConsoleSidebar.vue'
// 통합 관리자 종합현황도 콘솔 안에서 열리는 화면이므로 views에서 가져옵니다.
import AdminOverviewView from '../views/AdminOverviewView.vue'
import AdminMyPage from '../views/AdminMyPage.vue'
import AdminUserManagementView from '../views/AdminUserManagementView.vue'
// 거점 종합현황은 콘솔 레이아웃 안에서 열리는 화면이며, 화면 코드는 views에 둡니다.
import HubOverviewView from '../views/HubOverviewView.vue'
import AdminVehicleRegistration from '../components/AdminVehicleRegistration.vue'
import AdminVehicleVisits from '../components/AdminVehicleVisits.vue'
import AdminVehicleTracksView from '../views/AdminVehicleTracksView.vue'
import AdminDisinfectionFacilitiesView from '../views/AdminDisinfectionFacilitiesView.vue'
import AdminCheckpointsView from '../views/AdminCheckpointsView.vue'
import AdminViolationsView from '../views/AdminViolationsView.vue'
import HubPlateRecognitionView from '../views/HubPlateRecognitionView.vue'

// 비동기 화면을 불러오는 동안에도 조회 화면과 같은 중앙 로딩 모달을 표시합니다.
const AsyncViewLoading = () => h(ApiQueryStatus, { pending: true });
// 차트 라이브러리는 방역통계 메뉴를 열 때 불러옵니다.
const AdminBiosecurityStatsView = defineAsyncComponent({
  loader: () => import('../views/AdminBiosecurityStatsView.vue'), loadingComponent: AsyncViewLoading,
});
const HubEquipmentMonitoringView = defineAsyncComponent({
  loader: () => import('../views/HubEquipmentMonitoringView.vue'), loadingComponent: AsyncViewLoading,
});

// 2차 개발 때 true로 바꾸면 거점 종합현황의 설비 카드, 조회, 알림을 통한 화면 이동을 함께 켭니다.
const SHOW_HUB_OVERVIEW_EQUIPMENT = false

// 로그인 화면이 전달한 계정으로 역할을 구분합니다. 자식이 보낸 로그아웃 이벤트는 로그인 화면에 전달합니다.
const props = defineProps({
  account: { type: Object, required: true },
  profileSaveError: { type: String, default: '' },
  profileBusy: Boolean,
  userManagement: { type: Object, default: null },
})
const emit = defineEmits(['logout', 'save-profile', 'change-profile-password', 'clear-profile-error'])
const demoMode = isDemoMode()
const isHub = computed(() => ['HUB_ADMIN', '거점소독시설 관리자'].includes(props.account.role))
const isControlAdmin = computed(() => ['CONTROL_ADMIN', '관리자', '통합관리자'].includes(props.account.role))
// 비활성 메뉴 정의는 보존하되 화면 이동과 복원에 쓰이는 메뉴 목록에서는 제외합니다.
const groups = computed(() => (isHub.value ? HUB_MENUS : ADMIN_MENUS).filter((item) =>
  !item.disabled && (item.label !== '방역 미이행 탐지' || isControlAdmin.value),
))
const roleLabel = computed(() => (isHub.value ? '거점소독시설 관리자' : '관리자'))

// shallowRef는 선택한 메뉴 객체를 그대로 보관합니다. 사이드바는 같은 객체인지 비교해 선택 표시를 합니다.
const overview = { label: '종합현황' }
// 마이페이지는 두 역할의 헤더에서만 진입하는 공통 화면입니다.
const myPage = { label: '마이페이지' }
// 2차 개발에서 상세보기와 알림을 연결할 수 있도록 모니터링 화면을 유지합니다.
const hubEquipmentPage = { label: '소독설비 모니터링' }
const selected = shallowRef(overview)
// 탐지 상세에서 전달한 차량과 날짜는 이동 경로 화면을 처음 열 때 사용합니다.
const trackTarget = shallowRef(null)
const heading = ref(null)
// 로그인한 역할에 따라 같은 종합현황 메뉴에서 서로 다른 본문을 표시합니다.
const showOverview = computed(() => selected.value === overview)
const showHubOverview = computed(() => isHub.value && showOverview.value)

// 종합현황을 열 때 계정 역할이 정한 API를 호출하고, 알림은 업무 메뉴와 관계없이 공유합니다.
const dashboard = useApiQuery(() => !demoMode && showOverview.value, (_, signal) =>
  loadDashboard(isHub.value, {}, signal),
)
const notifications = useApiQuery(() => !demoMode, (_, signal) => loadNotifications({ size: 10 }, signal))
const { stop: stopNotificationStream, connectionMessage: alertsConnectionMessage } = useNotificationStream({
  enabled: () => !demoMode,
  account: props.account,
  notifications,
  onSelectAlert: openAlertTarget,
})
// 새 탐지 알림이 목록에 들어오면 열려 있는 탐지 화면이 다시 조회합니다. 첫 조회는 기준값만 잡습니다.
const violationRefreshKey = ref(0)
let lastViolationId
watch(notifications.data, (data) => {
  if (!data) return
  const newest = Math.max(0, ...(data.items ?? [])
    .filter((item) => item.category === 'VIOLATION').map((item) => Number(item.notificationId)))
  if (lastViolationId !== undefined && newest > lastViolationId) violationRefreshKey.value += 1
  lastViolationId = Math.max(newest, lastViolationId ?? 0)
})
// 카드가 표시될 때만 담당 시설의 설비명과 최신 센서 측정값을 조회합니다.
const equipment = useApiQuery(() => SHOW_HUB_OVERVIEW_EQUIPMENT && !demoMode && showHubOverview.value, (_, signal) =>
  getData('/hub/equipments/monitoring', {}, signal),
)
const EMPTY_HUB_DASHBOARD = {
  entries: 0,
  complianceRate: 0,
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
    entries: kpi.todayEntries,
    complianceRate: kpi.complianceRate,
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
    hourly: hourlyTrend.map(({ hour, entryCount }) => ({ hour: String(hour).padStart(2, '0') + '시', count: entryCount })),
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
      kind: vehicleTypes[item.vehicleType] ?? item.vehicleType ?? '—', status: '완료',
      certificate: item.certificateNo ? '발급 완료' : '미발급',
      certificateNo: item.certificateNo,
    })),
    suspects: recentViolations.map((item) => ({
      id: item.violationId, plate: item.plateNumber ?? '—', time: displayDateTime(item.detectedAt),
      reason: violationLabels[item.violationType] ?? item.violationType ?? '—',
      status: reviewLabels[item.reviewStatus] ?? '확인 필요',
      tone: ({ PENDING: 'failed', IN_PROGRESS: 'retry', DONE: 'normal' })[item.reviewStatus] ?? 'failed',
    })),
  }
})
// 차량 등록 정보 조회는 통합 관리자 메뉴에서만 엽니다.
const showVehicleRegistration = computed(() => !isHub.value && selected.value.label === '차량 등록 정보 조회')

// 업무 API 경로는 역할마다 다르지만, 두 출입 이력 메뉴는 같은 시연 화면을 사용합니다.
const showVehicleVisits = computed(() => selected.value.label === '차량 출입 이력 조회')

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

// 방역 미이행 탐지는 통합 관리자에게만 연결합니다. 기존 거점 화면 코드는 별도로 보존합니다.
const showAdminViolations = computed(
  () => isControlAdmin.value && selected.value.api === 'GET /api/biosecurity-violations',
)

// 방역통계 API 메뉴를 선택한 통합 관리자에게 통계 화면을 보여 줍니다.
const showBiosecurityStats = computed(
  () => !isHub.value && selected.value.api === 'GET /api/admin/biosecurity-statistics',
)

// 사용자 관리는 통합 관리자 역할에서만 표시합니다.
const showUserManagement = computed(() => !isHub.value && selected.value.label === '사용자 관리')

// 번호판 인식은 담당 시설의 인식 기록을 보는 거점 관리자 업무 화면입니다.
const showHubPlateRecognition = computed(
  () => isHub.value && selected.value.api === 'GET /api/hub/plate-events',
)

const showEquipment = computed(() => isHub.value && selected.value === hubEquipmentPage)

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
// 시연 모드에서도 단건·전체 읽음 표시와 미읽음 배지가 반영되도록 로컬 상태를 유지합니다.
const demoReadKeys = ref(new Set())
const demoAllRead = ref(false)
const markingAllRead = ref(false)
const pendingReadIds = new Set()

const alerts = computed(() => {
  if (demoMode) {
    const source = isHub.value ? HUB_OVERVIEW_ALERTS : adminAlerts
    return source.map((item, index) => {
      const key = item.id ?? `${item.text}-${index}`
      const read = demoAllRead.value || demoReadKeys.value.has(key)
      return { ...item, demoKey: key, unread: read ? false : item.unread }
    })
  }
  return notifications.data.value?.items.map((item) => ({
    id: item.notificationId,
    text: item.title,
    category: item.category,
    time: displayAlertTime(item.createdAt),
    fullTime: displayDateTime(item.createdAt),
    createdAt: item.createdAt,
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

function findPageByLabel(label) {
    if (!label || label === overview.label) return overview;
    if (label === myPage.label) return myPage;
    // 알림을 눌러도 읽음만 처리하고, 저장된 직전 화면으로도 모니터링을 열지 않습니다.
    if (SHOW_HUB_OVERVIEW_EQUIPMENT && isHub.value && label === hubEquipmentPage.label) return hubEquipmentPage;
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
        const target = savedMenu ? findPageByLabel(savedMenu) : null;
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
async function openPage(page, target = null) {
    // 전달된 임의 메뉴 객체보다 현재 역할의 활성 메뉴 정의를 우선하여 내부 식별자로도 우회하지 못하게 합니다.
    const allowed = page?.label ? findPageByLabel(page.label) : null;
    if (!allowed) return;
    trackTarget.value = target;
    selected.value = allowed;
    page = allowed;
    closeOverlays();
    if (typeof sessionStorage !== 'undefined') {
        if (page === overview) sessionStorage.removeItem(CONSOLE_MENU_KEY);
        else sessionStorage.setItem(CONSOLE_MENU_KEY, page.label);
    }
    await nextTick();
    heading.value?.focus();
}

// 상세보기와 알림은 사이드바 메뉴와 메뉴에 숨겨 둔 설비 화면을 같은 방식으로 엽니다.
function openViolationTrack(target) {
    if (!isControlAdmin.value) return;
    const page = findPageByLabel('차량 이동 경로 조회');
    if (page) openPage(page, target);
}

// 역할 전환 시 직전 역할의 탐지 화면이 남지 않도록 활성 메뉴를 다시 확인합니다.
watch(groups, () => {
    if (!findPageByLabel(selected.value.label)) openPage(overview);
});

function openOverviewSection(label) {
    const page = findPageByLabel(label);
    if (page) openPage(page);
}

// 단건 읽음 API 결과를 확인한 뒤 목록 상태와 미읽음 건수를 갱신합니다.
async function markAlertRead(alert) {
    if (!alert?.unread) return;
    if (demoMode) {
        if (alert.demoKey != null) {
            const next = new Set(demoReadKeys.value);
            next.add(alert.demoKey);
            demoReadKeys.value = next;
        }
        return;
    }
    const id = alert.id;
    if (id == null || pendingReadIds.has(id)) return;
    pendingReadIds.add(id);
    try {
        await markNotificationRead(id);
        const current = notifications.data.value;
        if (!current) return;
        let decremented = false;
        const nextItems = (current.items ?? []).map((item) => {
            if (item.notificationId === id && !item.isRead) {
                decremented = true;
                return { ...item, isRead: true };
            }
            return item;
        });
        notifications.data.value = {
            ...current,
            unreadCount: decremented ? Math.max(0, (current.unreadCount ?? 0) - 1) : current.unreadCount,
            items: nextItems,
        };
    } catch (error) {
        showToast(apiMessage(error, '알림 읽음 처리에 실패했습니다.'), 'error');
    } finally {
        pendingReadIds.delete(id);
    }
}

// 헤더의 모두 읽음 버튼으로 권한 범위 내 미읽음 알림을 일괄 읽음 처리합니다.
async function markAllAlertsRead() {
    if (markingAllRead.value) return;
    if (demoMode) {
        demoAllRead.value = true;
        return;
    }
    const current = notifications.data.value;
    if (!current || !(current.unreadCount > 0 || current.items?.some((item) => !item.isRead))) return;
    markingAllRead.value = true;
    try {
        await markAllNotificationsRead();
        const latest = notifications.data.value;
        if (!latest) return;
        notifications.data.value = {
            ...latest,
            unreadCount: 0,
            items: (latest.items ?? []).map((item) => (item.isRead ? item : { ...item, isRead: true })),
        };
    } catch (error) {
        showToast(apiMessage(error, '알림 모두 읽음 처리에 실패했습니다.'), 'error');
    } finally {
        markingAllRead.value = false;
    }
}

// 헤더 알림을 클릭하면 읽음 처리 후 알림 내용과 관련된 업무 화면으로 바로 이동합니다.
function openAlertTarget(alert) {
    markAlertRead(alert);
    const text = alert?.text ?? '';
    let label = overview.label;
    // 탐지 알림은 제목과 관계없이 탐지 화면으로 보냅니다. 거점은 기존 제목 규칙을 따릅니다.
    if (alert?.category === 'VIOLATION' && !isHub.value) label = '방역 미이행 탐지';
    else if (/통계|보고서/.test(text)) label = isHub.value ? overview.label : '방역통계';
    // 설비 상태 알림에 '의심'이 있어도 설비 화면으로 연결합니다.
    else if (/설비|센서|압력|온도|약제|고장|펌프/.test(text)) {
        label = isHub.value ? hubEquipmentPage.label : '거점 소독시설 현황';
    } else if (/미이행|이행|의심|위반|방역/.test(text)) {
        // 거점은 읽음 처리를 유지하고 탐지 화면으로 이동하지 않습니다.
        if (isHub.value) return;
        label = '방역 미이행 탐지';
    }
    else if (/초소|통신|GPS/i.test(text)) label = isHub.value ? overview.label : '통제초소 현황';
    else if (/거점|소독시설/.test(text)) label = isHub.value ? overview.label : '거점 소독시설 현황';
    // 거점의 필증 관련 알림은 번호판 인식·필증 작성 화면으로 엽니다.
    else if (isHub.value && /필증/.test(text)) label = '번호판 인식·필증 작성';
    openOverviewSection(label);
}

// 로그아웃 시 실시간 알림 연결을 닫고 직전 메뉴를 지운 뒤 로그인 화면으로 돌아갑니다.
function handleLogout() {
    stopNotificationStream();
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
        :alerts-connection-message="alertsConnectionMessage"
        :marking-all-read="markingAllRead"
        @retry-alerts="notifications.retry"
        @select-alert="openAlertTarget"
        @read-all-alerts="markAllAlertsRead"
        @toggle-sidebar="sidebarOpen = !sidebarOpen"
        @toggle-popover="togglePopover"
        @close-popover="popover = ''"
        @logout="handleLogout"
        @open-my-page="openPage(myPage)"
      />

      <!-- 헤더와 사이드바는 공유하고, 현재 메뉴와 계정에 따라 본문만 교체합니다. -->
      <main
        class="ops-main"
        :class="{
          'ops-main--overview': showOverview,
          'ops-main--vehicles':
            showVehicleRegistration ||
            showVehicleVisits ||
            showVehicleTracks ||
            showDisinfectionFacilities ||
            showCheckpoints ||
            showAdminViolations ||
            showBiosecurityStats ||
            showUserManagement ||
            showHubPlateRecognition,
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
          v-if="showOverview"
          :pending="dashboard.pending.value"
          :error="dashboard.error.value"
          @retry="dashboard.retry"
        />
        <HubOverviewView
          v-if="showHubOverview"
          :data="hubDashboard"
          :loading="!demoMode && !dashboard.data.value"
          :show-equipment-status="SHOW_HUB_OVERVIEW_EQUIPMENT"
          :equipment-query="equipment"
          @open-section="openOverviewSection"
        />
        <AdminOverviewView
          v-else-if="showOverview"
          :data="dashboard.data.value"
          :loading="!demoMode && !dashboard.data.value"
          @open-section="openOverviewSection"
        />
        <AdminVehicleRegistration v-else-if="showVehicleRegistration" />
        <AdminVehicleVisits v-else-if="showVehicleVisits" :show-summary="!isHub" />
        <AdminVehicleTracksView v-else-if="showVehicleTracks" :initial-target="trackTarget" />
        <AdminDisinfectionFacilitiesView v-else-if="showDisinfectionFacilities" />
        <AdminCheckpointsView v-else-if="showCheckpoints" />
        <AdminViolationsView v-else-if="showAdminViolations" :refresh-key="violationRefreshKey" @open-track="openViolationTrack" />
        <AdminBiosecurityStatsView v-else-if="showBiosecurityStats" />
        <AdminUserManagementView
          v-else-if="showUserManagement"
          :management="userManagement"
          :account-id="account.id"
        />
        <!-- 마이페이지는 로그인 계정만 수정하도록 인증 화면에 저장을 요청합니다. -->
        <AdminMyPage
          v-else-if="selected === myPage"
          :account="account"
          :role-label="roleLabel"
          :save-error="profileSaveError"
          :busy="profileBusy"
          @save="emit('save-profile', $event)"
          @change-password="emit('change-profile-password', $event)"
          @clear-error="emit('clear-profile-error')"
        />
        <!-- 로그인한 계정의 소속 시설을 필증 작성 화면으로 전달합니다. -->
        <HubPlateRecognitionView
          v-else-if="showHubPlateRecognition"
          :facility="account.organization || ''"
          :facility-id="account.facilityId"
          :facility-address="account.facilityAddress"
          :facility-region="account.facilityRegion"
        />
        <HubEquipmentMonitoringView v-else-if="showEquipment" />
      </main>
    </div>
  </div>
</template>
