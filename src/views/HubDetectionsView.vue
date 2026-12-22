<!-- 거점소독시설관리자의 방역미이행 탐지 화면 -->

<script setup>
import { computed, defineAsyncComponent, nextTick, ref, watch } from 'vue'
import {
  CarFront,
  CircleCheck,
  ClipboardList,
  Droplets,
  FileText,
  FlaskConical,
  History,
  Maximize,
  Minimize,
  Radio,
  Settings,
  Timer,
  TriangleAlert,
} from 'lucide-vue-next'
import cameraImage from '../assets/images/hub-camera-demo.png'
import {
  createHubDetections,
  HUB_DETECTION_DAYS,
  HUB_DETECTION_STATES,
  HUB_FACILITY_EQUIPMENT,
  HUB_NORMAL_VEHICLES,
  HUB_RECENT_DETECTIONS,
} from '../api/hubDetectionDemo.js'
import { apiMessage, isDemoMode } from '../api/client.js'
import { datePart, displayDateTime, getData, postData, reviewLabels, vehicleTypes, violationLabels } from '../api/operations.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import { ElTableColumn } from 'element-plus'
import ApiQueryStatus from '../components/ApiQueryStatus.vue'
import AppConfirmDialog from '../components/AppConfirmDialog.vue'
import AppDataTable from '../components/AppDataTable.vue'
import AppPagination from '../components/AppPagination.vue'
import HubCameraStream from '../components/HubCameraStream.vue'
import { showToast } from '../utils/feedback.js';

const props = defineProps({ actor: { type: String, required: true } })
const demoMode = isDemoMode()
const demoDetections = ref(demoMode ? createHubDetections() : [])
const selectedId = ref(demoDetections.value[0]?.id ?? '')
// 화면에 네 관제 영역을 함께 유지하기 위해 두 목록은 세 건씩 조회합니다.
const PAGE_SIZE = 3
const detectionPage = ref(1)
const recentPage = ref(1)
const listing = useApiQuery(
  () => !demoMode && ({ page: detectionPage.value - 1, size: PAGE_SIZE }),
  (params, signal) => getData('/biosecurity-violations', params, signal),
)
const dashboard = useApiQuery(() => !demoMode, (_, signal) =>
  getData('/hub/biosecurity-violations/summary', { days: 7 }, signal))
// 현재 목록의 페이지와 관계없이 최근 7일의 최신 기록을 따로 조회합니다.
const recent = useApiQuery(() => !demoMode, (_, signal) => {
  const fromDate = datePart(new Date(Date.now() - 6 * 24 * 60 * 60 * 1000))
  return getData('/biosecurity-violations', { fromDate, size: 7 }, signal)
})
const recentDetections = computed(() => demoMode ? HUB_RECENT_DETECTIONS : recent.data.value?.items.map((item) => ({
  id: item.violationId, date: displayDateTime(item.detectedAt), plate: item.plateNumber ?? '—',
  reason: violationLabels[item.violationType] ?? item.violationType,
  result: reviewLabels[item.reviewStatus] ?? '—',
  tone: item.reviewStatus === 'DONE' ? 'normal' : item.reviewStatus === 'IN_PROGRESS' ? 'inspection' : 'stopped',
})) ?? [])
const detections = computed(() => demoMode ? demoDetections.value : listing.data.value?.items.map((item) => ({
  id: item.violationId, plate: item.plateNumber ?? '—', time: displayDateTime(item.detectedAt),
  kind: vehicleTypes[item.vehicleType] ?? item.vehicleType ?? '—',
  status: ({ PENDING: 'suspected', IN_PROGRESS: 'review', DONE: 'resolved' })[item.reviewStatus] ?? 'suspected',
  reason: violationLabels[item.violationType] ?? item.violationType,
})) ?? [])
const detectionPageCount = computed(() => demoMode
  ? Math.max(1, Math.ceil(demoDetections.value.length / PAGE_SIZE))
  : listing.data.value?.pageInfo.totalPages ?? 1)
const visibleDetections = computed(() => demoMode
  ? detections.value.slice((detectionPage.value - 1) * PAGE_SIZE, detectionPage.value * PAGE_SIZE)
  : detections.value)
const recentPageCount = computed(() => Math.max(1, Math.ceil(recentDetections.value.length / PAGE_SIZE)))
const visibleRecent = computed(() => recentDetections.value.slice(
  (recentPage.value - 1) * PAGE_SIZE, recentPage.value * PAGE_SIZE,
))
const selectedRow = computed(() =>
  visibleDetections.value.find((item) => item.id === selectedId.value) ?? visibleDetections.value[0],
)

// 서버에서 목록 건수가 줄어든 경우에도 존재하는 페이지로 이동합니다.
watch(() => listing.data.value?.pageInfo.totalPages, (total) => {
  if (total != null && detectionPage.value > Math.max(1, total)) {
    detectionPage.value = Math.max(1, total)
  }
})
watch(recentPageCount, (total) => {
  if (recentPage.value > total) recentPage.value = total
})
const detail = useApiQuery(() => !demoMode && selectedRow.value?.id,
  (id, signal) => getData('/biosecurity-violations/' + id, {}, signal))
const selected = computed(() => {
  if (demoMode) return selectedRow.value
  const result = detail.data.value
  if (!result || result.violationId !== selectedRow.value?.id) return null
  return {
    ...selectedRow.value, registered: result.registered, category: result.vehicleCategory,
    lastDisinfection: displayDateTime(result.latestDisinfectionAt),
    certificate: ({ VALID: '유효', EXPIRED: '만료', NONE: '미확인' })[result.certificateStatus] ?? '미확인',
    explanation: violationLabels[result.detectedReason] ?? result.detectedReason,
    visits: result.entryRecord ? [{
      time: displayDateTime(result.entryRecord.enteredAt), detail: result.entryRecord.facilityName,
    }] : [],
    actions: result.actions.map((item) => ({
      time: displayDateTime(item.actedAt), detail: item.note || item.actionType, actor: item.actorName,
    })),
  }
})
const equipmentIcons = [CarFront, Droplets, Radio, FlaskConical]
const devices = computed(() => {
  if (demoMode) return HUB_FACILITY_EQUIPMENT.map((name, index) => ({ id: name, name, status: '정상', icon: equipmentIcons[index] }))
  return dashboard.data.value?.facilityDevices.map((device) => ({
    id: device.equipmentId, name: device.name, icon: Settings,
    status: ({ NORMAL: '정상', WARNING: '주의', FAULT: '이상' })[device.currentStatus] ?? '상태 미확인',
  })) ?? []
})
const enlarged = ref(false)
const expandButton = ref(null)
const showVisits = ref(false)
const showActionForm = ref(false)
const actionType = ref('')
const actionMemo = ref('');
const busy = ref(false);
const pendingRestrict = ref(false);

// 요약 카드의 상태 건수와 비율은 현재 시연 목록을 함께 사용해 조치 후에도 일치하게 합니다.
const statusCounts = computed(() => {
  const count = (status) => detections.value.filter((item) => item.status === status).length
  return {
    normal: HUB_NORMAL_VEHICLES + count('resolved'),
    suspected: count('suspected'),
    review: count('review'),
  }
})
const rate = (value) =>
  ((value / (HUB_NORMAL_VEHICLES + detections.value.length)) * 100).toFixed(1) + '%'
const sampleSummary = computed(() => [
  { label: '실시간 진입 차량', count: detections.value.length, icon: CarFront, tone: 'normal' },
  {
    label: '정상 이행',
    count: statusCounts.value.normal,
    rate: rate(statusCounts.value.normal),
    icon: CircleCheck,
    tone: 'normal',
  },
  {
    label: '미이행 의심',
    count: statusCounts.value.suspected,
    rate: rate(statusCounts.value.suspected),
    icon: TriangleAlert,
    tone: 'stopped',
  },
  {
    label: '확인 필요(기준 미달)',
    count: statusCounts.value.review,
    rate: rate(statusCounts.value.review),
    icon: TriangleAlert,
    tone: 'inspection',
  },
])
const summary = computed(() => {
  if (demoMode) return sampleSummary.value
  const kpi = dashboard.data.value?.kpi
  // 로딩 중에도 거점 방역 탐지 집계 카드 4개의 자리를 유지합니다.
  if (!kpi) return sampleSummary.value.map((card) => ({ ...card, count: '—', rate: '' }))
  const counts = [kpi.liveEnteringCount, kpi.fulfilledCount, kpi.suspectedCount, kpi.needsCheckCount]
  const rates = [null, kpi.fulfilledRate, kpi.suspectedRate, kpi.needsCheckRate]
  return sampleSummary.value.map((card, index) => ({
    ...card, count: counts[index], rate: rates[index] === null ? '' : rates[index] + '%',
  }))
})
const facilityStatus = computed(() => demoMode ? '정상 운영' :
  ({ NORMAL: '정상 운영', INSPECTING: '점검 중', STOPPED: '운영 중단' })[dashboard.data.value?.kpi.facilityStatus] ?? '—')
const DetectionBarChart = defineAsyncComponent(() => import('../components/ConsoleChart.vue'))

const trend = computed(() => !demoMode ? dashboard.data.value?.dailyTrend.map((point) => ({
  label: point.date.slice(5).replace('-', '/'), count: point.count,
})) ?? [] : [
  ...HUB_DETECTION_DAYS,
  { label: '12/10', count: detections.value.length },
])
const scaleMax = computed(() =>
  Math.max(2, Math.ceil((Math.max(...trend.value.map((item) => item.count)) + 1) / 2) * 2),
)
// 오늘 탐지 건수를 갱신하면 마지막 막대의 높이와 숫자가 함께 바뀝니다.
const chartOption = computed(() => ({
  animation: false,
  textStyle: { color: 'var(--auth-label)', fontSize: 11 },
  grid: { left: 24, right: 6, top: 16, bottom: 20 },
  tooltip: { trigger: 'axis', confine: true },
  xAxis: {
    type: 'category',
    data: trend.value.map(({ label }) => label),
    axisLabel: { interval: 0 },
    axisTick: { show: false },
  },
  yAxis: {
    type: 'value',
    max: scaleMax.value,
    minInterval: 1,
    splitLine: { lineStyle: { color: 'var(--vehicle-border)' } },
  },
  series: [
    {
      type: 'bar',
      data: trend.value.map(({ count }, index) => ({
        value: count,
        itemStyle: {
          color: index === trend.value.length - 1 ? 'var(--status-normal)' : 'var(--chart-1)',
        },
      })),
      itemStyle: { borderRadius: [4, 4, 0, 0] },
      label: { show: true, position: 'top', color: 'var(--auth-label)', fontWeight: 700 },
    },
  ],
}))

function changeDetectionPage(page) {
  detectionPage.value = page
  selectDetection('')
}

function selectDetection(id) {
  selectedId.value = id
  showVisits.value = false
  closeActionForm()
}

async function toggleCamera() {
  enlarged.value = !enlarged.value
  await nextTick()
  expandButton.value?.focus()
}

function closeCamera(event) {
  if (!enlarged.value) return
  event.stopPropagation()
  toggleCamera()
}

function closeActionForm() {
  showActionForm.value = false
  actionType.value = ''
  actionMemo.value = ''
}

const koreaTime = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
})

// 출입 제한처럼 현장 영향이 큰 조치는 저장 전에 공통 확인창으로 한 번 더 확인합니다.
function handleActionSubmit() {
    if (!actionType.value || !actionMemo.value.trim() || !selected.value || busy.value) return;
    if (actionType.value === '출입 제한') {
        pendingRestrict.value = true;
        return;
    }
    saveAction();
}

function closeRestrictDialog() {
    pendingRestrict.value = false;
}

async function confirmRestrictAction() {
    closeRestrictDialog();
    await saveAction();
}

// 조치는 화면의 시연 기록에만 저장합니다. 완료를 선택하면 상태도 함께 바뀝니다.
async function saveAction() {
  if (!actionType.value || !actionMemo.value.trim() || !selected.value || busy.value) return
  const row = selected.value
  if (!demoMode) {
    // 서버의 조치 유형과 확인 상태를 각각 보내고, 저장 결과를 다시 조회합니다.
    const completed = actionType.value === '확인 완료'
    busy.value = true
    try {
      await postData('/biosecurity-violations/' + row.id + '/actions', {
        actionType: actionType.value === '출입 제한' ? 'RESTRICT_ENTRY' : 'OTHER',
        reviewStatus: completed ? 'DONE' : 'IN_PROGRESS',
        reviewResult: completed ? 'OTHER' : undefined,
        note: actionMemo.value,
      })
      closeActionForm()
      showToast('조치 이력이 등록되었습니다.');
      listing.retry()
      dashboard.retry()
      recent.retry()
    } catch (error) {
      showToast(apiMessage(error, '조치를 등록하지 못했습니다. 다시 시도해 주세요.'), 'error');
    } finally {
      busy.value = false
    }
    return
  }
  row.actions.unshift({
    time: koreaTime.format(new Date()).replaceAll('-', '.'),
    detail: actionType.value + ' · ' + actionMemo.value.trim(),
    actor: props.actor,
  })
  // 출입 제한은 의심 상태를 그대로 두고 제한 조치만 기록합니다.
  if (actionType.value === '확인 완료') row.status = 'resolved'
  else if (actionType.value === '확인 진행') row.status = 'review'
  closeActionForm()
  showToast('시연용 조치 이력이 등록되었습니다.');
}
</script>

<template>
  <div class="vehicle-register hub-detections">
    <p class="overview-intro">
      차량의 소독 미실시, 소독 기준 미달 등 방역 미이행이 의심되는 대상을 탐지하고 관리합니다.
    </p>
    <ApiQueryStatus :pending="listing.pending.value" :error="listing.error.value" @retry="listing.retry" />
    <!-- 목록과 요약은 별도로 조회하지만 동시에 로딩 문양을 두 번 표시하지 않습니다. -->
    <ApiQueryStatus :pending="dashboard.pending.value && !listing.pending.value" :error="dashboard.error.value" @retry="dashboard.retry" />
    <div
      class="vehicle-register__summary facility-overview__summary hub-detections__summary"
      aria-label="거점 방역 탐지 집계"
    >
      <article
        v-for="card in summary"
        :key="card.label"
        class="vehicle-register__card facility-overview__stat"
        :class="'facility-tone--' + card.tone"
      >
        <div>
          <h2>{{ card.label }}</h2>
          <p>
            <strong>{{ card.count }}</strong> 대 <small v-if="card.rate">({{ card.rate }})</small>
          </p>
        </div>
        <div class="facility-overview__symbol">
          <span class="vehicle-register__mark"
            ><component :is="card.icon" aria-hidden="true"
          /></span>
        </div>
      </article>
      <article class="vehicle-register__card facility-overview__stat facility-tone--normal">
        <div>
          <h2>시설 운영 상태</h2>
          <p><span class="facility-overview__badge">{{ facilityStatus }}</span></p>
        </div>
        <div class="facility-overview__symbol">
          <span class="vehicle-register__mark"><Settings aria-hidden="true" /></span>
        </div>
      </article>
    </div>

    <div class="hub-detections__body">
      <div class="hub-detections__left">
        <section class="vehicle-register__card" aria-labelledby="hub-detection-monitor">
          <header class="gps-panel__header">
            <h2 id="hub-detection-monitor">
              <Timer aria-hidden="true" />실시간 차량·시설 모니터링
            </h2>
          </header>
          <div class="hub-detections__monitor">
            <!-- 실제 CCTV가 연결되기 전에는 기존 시연용 장면을 사용합니다. 상세에서 과거 차량을 골라도 영상은 바뀌지 않습니다. -->
            <div
              class="hub-plate__camera hub-detections__camera"
              :class="{ 'hub-plate__camera--expanded': enlarged }"
              @keydown.esc="closeCamera"
            >
              <div v-if="demoMode" class="hub-plate__camera-frame">
                <img :src="cameraImage" alt="소독시설에 진입하는 시연용 화물차" />
                <span v-if="demoMode" class="hub-plate__camera-plate">{{ detections[0]?.plate }}</span>
              </div>
              <HubCameraStream v-else class="hub-plate__camera-frame hub-detections__live-frame" />
              <span v-if="demoMode" class="hub-plate__camera-label"
                ><span aria-hidden="true"></span> 시연 영상 <b>|</b> Camera 01</span
              >
              <div class="hub-plate__camera-actions">
                <button
                  ref="expandButton"
                  type="button"
                  :aria-label="enlarged ? '탐지 영상 크게 보기 닫기' : '탐지 영상 크게 보기'"
                  :aria-expanded="enlarged"
                  @click="toggleCamera"
                >
                  <component :is="enlarged ? Minimize : Maximize" aria-hidden="true" />
                </button>
              </div>
            </div>
            <section class="hub-detections__equipment" aria-label="시설 상태">
              <h3>
                시설 상태 <span class="facility-overview__badge">{{ facilityStatus }}</span>
              </h3>
              <ul>
                <li v-for="device in devices" :key="device.id">
                  <component :is="device.icon" aria-hidden="true" /><span>{{ device.name }}</span>
                  <span class="facility-overview__badge">{{ device.status }}</span>
                </li>
                <li>
                  <Settings aria-hidden="true" /><span>전체 가동 상태</span
                  ><span class="facility-overview__badge">{{ facilityStatus }}</span>
                </li>
              </ul>
            </section>
          </div>
        </section>

        <section
          class="vehicle-register__card vehicle-register__results"
          aria-labelledby="hub-detection-list"
        >
          <header class="vehicle-register__results-header">
            <h2 id="hub-detection-list">
              <TriangleAlert aria-hidden="true" />미이행 의심 대상 목록
              <span>({{ demoMode ? detections.length : listing.data.value?.pageInfo.totalElements ?? 0 }}건)</span>
            </h2>
          </header>
          <div class="app-grid-body vehicle-register__table">
            <AppDataTable
              :data="visibleDetections"
              row-key="id"
              :current-row-key="selectedRow?.id ?? ''"
              aria-label="미이행 의심 대상 목록"
              height="100%"
              empty-text="탐지 내역이 없습니다."
              :row-class-name="({ row }) => (selectedRow?.id === row.id ? 'hub-detections__selected is-selected' : '')"
              clickable
              @row-click="(row) => !busy && selectDetection(row.id)"
            >
              <ElTableColumn label="번호" width="58">
                <template #default="{ $index }">{{ (detectionPage - 1) * PAGE_SIZE + $index + 1 }}</template>
              </ElTableColumn>
              <ElTableColumn prop="time" label="탐지 일시" min-width="135" />
              <ElTableColumn prop="plate" label="차량번호" min-width="105" />
              <ElTableColumn prop="kind" label="차량 유형" min-width="105" />
              <ElTableColumn prop="reason" label="의심 유형" min-width="150" />
              <ElTableColumn label="상태" width="96">
                <template #default="{ row }">
                  <span
                    class="facility-overview__badge"
                    :class="'facility-tone--' + HUB_DETECTION_STATES[row.status].tone"
                    >{{ HUB_DETECTION_STATES[row.status].label }}</span
                  >
                </template>
              </ElTableColumn>
              <ElTableColumn label="조치" width="76" fixed="right">
                <template #default="{ row }">
                  <button
                    class="hub-plate__detail-button"
                    type="button"
                    :aria-label="row.plate + ' 탐지 상세'"
                    :aria-pressed="selectedRow?.id === row.id"
                    :disabled="busy"
                    @click.stop="selectDetection(row.id)"
                  >
                    상세
                  </button>
                </template>
              </ElTableColumn>
            </AppDataTable>
          </div>
          <AppPagination
            :current-page="detectionPage"
            :page-count="detectionPageCount"
            :disabled="listing.pending.value || busy"
            label="미이행 의심 대상 목록 페이지"
            @change="changeDetectionPage"
          />
        </section>

        <div class="hub-detections__bottom">
          <section class="vehicle-register__card vehicle-register__results">
            <header class="vehicle-register__results-header">
              <h2><FileText aria-hidden="true" />최근 탐지 기록 <span>(최근 7일)</span></h2>
            </header>
            <ApiQueryStatus :pending="recent.pending.value" :error="recent.error.value" @retry="recent.retry" />
            <div class="app-grid-body vehicle-register__table">
              <AppDataTable
                :data="visibleRecent"
                aria-label="최근 탐지 기록"
                height="100%"
                empty-text="최근 7일간의 탐지 기록이 없습니다."
              >
                <ElTableColumn label="번호" width="56">
                  <template #default="{ $index }">{{ (recentPage - 1) * PAGE_SIZE + $index + 1 }}</template>
                </ElTableColumn>
                <ElTableColumn prop="date" label="탐지 일시" min-width="130" />
                <ElTableColumn prop="plate" label="차량번호" min-width="100" />
                <ElTableColumn prop="reason" label="의심 유형" min-width="135" />
                <ElTableColumn label="처리 결과" width="96">
                  <template #default="{ row }">
                    <span
                      class="facility-overview__badge"
                      :class="'facility-tone--' + row.tone"
                      >{{ row.result }}</span
                    >
                  </template>
                </ElTableColumn>
              </AppDataTable>
            </div>
            <AppPagination
              v-model:current-page="recentPage"
              :page-count="recentPageCount"
              :disabled="recent.pending.value"
              label="최근 탐지 기록 페이지"
            />
          </section>
          <section class="vehicle-register__card vehicle-register__results">
            <header class="vehicle-register__results-header">
              <h2><History aria-hidden="true" />일자별 미이행 탐지 추이</h2>
            </header>
            <DetectionBarChart
              class="hub-detections__chart"
              :option="chartOption"
              :aria-label="trend.map(({ label, count }) => label + ' ' + count + '건').join(', ')"
            />
          </section>
        </div>
      </div>

      <!-- 상세, 차량 이력, 조치 양식은 모두 사용자가 선택한 한 건에 연결됩니다. -->
      <ApiQueryStatus :pending="detail.pending.value" :error="detail.error.value" @retry="detail.retry" />
      <section
        v-if="selected"
        class="vehicle-register__card hub-detections__detail"
        aria-labelledby="hub-detection-detail"
      >
        <header class="gps-panel__header">
          <h2 id="hub-detection-detail"><ClipboardList aria-hidden="true" />상세 확인</h2>
        </header>
        <div class="hub-detections__identity">
          <strong class="hub-plate__number">{{ selected.plate }}</strong>
          <span
            class="facility-overview__badge"
            :class="'facility-tone--' + HUB_DETECTION_STATES[selected.status].tone"
            >{{ HUB_DETECTION_STATES[selected.status].label }}</span
          >
        </div>
        <dl class="violation-detail hub-detections__properties">
          <div>
            <dt>차량 구분</dt>
            <dd>{{ demoMode ? '축산관계차량' : selected.category || '—' }}</dd>
          </div>
          <div>
            <dt>차량 유형</dt>
            <dd>{{ selected.kind }}</dd>
          </div>
          <div>
            <dt>등록 여부</dt>
            <dd>
              <span class="facility-overview__badge facility-tone--normal">{{
                selected.registered ? '등록됨' : '미등록'
              }}</span>
            </dd>
          </div>
          <div>
            <dt>최근 소독 이력</dt>
            <dd>{{ selected.lastDisinfection }}</dd>
          </div>
          <div>
            <dt>소독필증</dt>
            <dd>
              <span class="facility-overview__badge facility-tone--stopped">{{
                selected.certificate
              }}</span>
            </dd>
          </div>
        </dl>
        <section class="hub-detections__reason">
          <h3><History aria-hidden="true" />탐지 사유</h3>
          <p><TriangleAlert aria-hidden="true" />{{ selected.explanation }}</p>
        </section>
        <section class="hub-detections__actions-log">
          <h3><ClipboardList aria-hidden="true" />조치 이력</h3>
          <div class="app-grid-body vehicle-register__table">
            <AppDataTable :data="selected.actions" aria-label="조치 이력" empty-text="등록된 조치 이력이 없습니다.">
              <ElTableColumn prop="time" label="일시" width="135" />
              <ElTableColumn prop="detail" label="조치 내용" min-width="140" />
              <ElTableColumn prop="actor" label="처리자" width="90" />
            </AppDataTable>
          </div>
        </section>
        <section v-if="showVisits" id="hub-detection-visits" class="hub-detections__visits">
          <h3>차량 이력</h3>
          <ul>
            <li v-for="visit in selected.visits" :key="visit.time">
              <time>{{ visit.time }}</time> {{ visit.detail }}
            </li>
          </ul>
        </section>
        <form
          v-if="showActionForm"
          id="hub-detection-action"
          class="hub-detections__form"
          @submit.prevent="handleActionSubmit"
        >
          <h3>조치 등록</h3>
          <label
            >조치 유형<select v-model="actionType" required>
              <option value="" disabled>유형 선택</option>
              <option>확인 진행</option>
              <option>확인 완료</option>
              <option value="출입 제한">{{ demoMode ? '출입 제한' : '출입 제한 기록' }}</option>
            </select></label
          >
          <label
            >조치 내용<input
              v-model.trim="actionMemo"
              required
              maxlength="120"
              placeholder="조치 내용을 입력하세요."
          /></label>
          <div class="hub-detections__buttons">
            <ApiQueryStatus :pending="busy" label="조치 등록 중" />
            <button type="button" :disabled="busy" @click="closeActionForm">취소</button
            ><button class="hub-detections__primary" type="submit" :disabled="busy">등록</button>
          </div>
        </form>
        <div class="hub-detections__buttons hub-detections__detail-footer">
          <button
            type="button"
            :aria-expanded="showVisits"
            :aria-controls="showVisits ? 'hub-detection-visits' : undefined"
            @click="showVisits = !showVisits"
          >
            차량 이력 조회
          </button>
          <button
            class="hub-detections__primary"
            type="button"
            :aria-expanded="showActionForm"
            :aria-controls="showActionForm ? 'hub-detection-action' : undefined"
            @click="showActionForm ? closeActionForm() : (showActionForm = true)"
          >
            조치 등록
          </button>
        </div>
      </section>
    </div>
    <!-- 현장 출입 통제에 영향을 주는 출입 제한 조치는 확인 후에만 기록합니다. -->
    <AppConfirmDialog
      v-model="pendingRestrict"
      title="출입 제한 조치 확인"
      confirm-text="출입 제한 기록"
      confirm-tone="danger"
      :busy="busy"
      @cancel="closeRestrictDialog"
      @confirm="confirmRestrictAction"
    >
      <p>
        {{ selected?.plate }} 차량에 출입 제한 조치를 기록하시겠습니까? 등록된 내용은 현장 방역 조치
        이력에 남습니다.
      </p>
    </AppConfirmDialog>
  </div>
</template>
