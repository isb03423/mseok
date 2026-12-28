<!-- 관리자의 방역미이행탐지 화면 -->

<script setup>
import { computed, defineAsyncComponent, ref, watch } from 'vue'
import { ClipboardCheck, Route, TriangleAlert, Truck } from 'lucide-vue-next'
import { ElTableColumn } from 'element-plus'
import { loadDemoPlateCorrection } from '../api/hubPlateDemo.js'
import { ADMIN_VIOLATIONS, VIOLATION_STATES, VIOLATION_TYPES } from '../api/adminViolationDemo.js'
import { isDemoMode } from '../api/client.js'
import { datePart, displayDateTime, getData, violationLabels } from '../api/operations.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import ApiQueryStatus from '../components/ApiQueryStatus.vue'
import AppDataTable from '../components/AppDataTable.vue'
import AppPagination from '../components/AppPagination.vue'

const DetectionBarChart = defineAsyncComponent(() => import('../components/ConsoleChart.vue'))

// 화면 시연 자료를 기본값으로 쓰되, 추후 같은 구조의 응답을 넘기면 집계와 목록을 함께 갱신합니다.
const props = defineProps({
  items: { type: Array, default: () => ADMIN_VIOLATIONS },
  refreshKey: { type: Number, default: 0 },
})
const emit = defineEmits(['open-track'])
// 머리글과 본문 7행을 배치해 첨부 화면의 표 높이에서 행 간격이 과하게 늘어나지 않게 합니다.
const PAGE_SIZE = 7
const page = ref(1)
const selectedId = ref('')
const plateDraft = ref('')
const searchPlate = ref('')
const demoMode = isDemoMode();
const fmt = new Intl.NumberFormat('ko-KR');
const listing = useApiQuery(() => !demoMode && ({ page: page.value - 1, size: PAGE_SIZE, plateNumber: searchPlate.value }),
  (params, signal) => getData('/biosecurity-violations', params, signal))
const summary = useApiQuery(() => !demoMode, (_, signal) =>
  getData('/admin/biosecurity-violations/summary', {}, signal))
// 새 탐지가 오면 검색 조건, 페이지, 입력 중인 값을 유지한 채 다시 읽습니다.
watch(() => props.refreshKey, () => {
  listing.refresh()
  summary.refresh()
})
// 이 화면의 탐지 유형명은 차트, 목록, 상세에서 동일하게 표시합니다.
const displayTypeLabel = (label) =>
  label === violationLabels.NO_REDISINFECT_AFTER_RISK ? '진입 거절 차량' : label
const typeLabel = (code) => displayTypeLabel(violationLabels[code] ?? code ?? '—')

// 요약과 차트는 목록을 세어 계산합니다. 별도 숫자를 적어 두지 않아 목록이 바뀌어도 집계가 어긋나지 않습니다.
const sampleCards = computed(() => [
  { label: '금일 탐지', count: props.items.length, tone: 'stopped', icon: TriangleAlert },
  {
    label: '확인 필요',
    count: props.items.filter((item) => item.status === 'required').length,
    tone: 'stopped',
    icon: TriangleAlert,
  },
  {
    label: '확인 중',
    count: props.items.filter((item) => item.status === 'reviewing').length,
    tone: 'inspection',
    icon: ClipboardCheck,
  },
  {
    label: '조치 완료',
    count: props.items.filter((item) => item.status === 'resolved').length,
    tone: 'normal',
    icon: Truck,
  },
])
const cards = computed(() => {
  if (demoMode) return sampleCards.value
  const data = summary.data.value?.kpi
  // 로딩 중에도 상단 탐지 집계 카드 4개의 자리를 유지합니다.
  if (!data) return sampleCards.value.map((card) => ({ ...card, count: null }))
  const counts = [data.todayDetectedCount, data.needsCheckCount, data.inProgressCount, data.completedCount]
  return sampleCards.value.map((card, index) => ({ ...card, count: counts[index] }))
})
const types = computed(() => {
  const counts = !demoMode ? summary.data.value?.byType ?? [] : Object.entries(VIOLATION_TYPES).map(([id, type]) => ({
    label: type.label,
    count: props.items.filter((item) => item.type === id).length,
  }))
  // 번호판 인식 실패는 유형별 현황에서만 숨기고 탐지 목록에는 표시합니다.
  return counts.filter(({ label }) => label !== violationLabels.RECOGNITION_FAIL)
    .map((type) => ({ ...type, label: displayTypeLabel(type.label) }))
})
const scaleMax = computed(() =>
  Math.max(4, Math.ceil((Math.max(0, ...types.value.map((type) => type.count)) + 1) / 4) * 4),
)

// 목록을 다시 집계하면 막대와 건수 라벨에 같은 값을 전달합니다.
const chartOption = computed(() => ({
  animation: false,
  grid: { left: 0, right: 0, top: 0, bottom: 0, outerBoundsMode: 'none' },
  tooltip: { trigger: 'axis', confine: true },
  xAxis: { type: 'value', show: false, max: scaleMax.value },
  yAxis: {
    type: 'category',
    show: false,
    inverse: true,
    data: types.value.map(({ label }) => label),
  },
  series: [
    {
      type: 'bar',
      data: types.value.map(({ count }) => count),
      barMaxWidth: 17,
      showBackground: true,
      backgroundStyle: { color: 'var(--auth-hover)', borderRadius: 5 },
      itemStyle: { color: 'var(--status-danger)', borderRadius: 5 },
    },
  ],
}))

// 현재 페이지에 선택이 없으면 해당 페이지 첫 행의 상세를 보여 줍니다.
// 시연 목록은 최종 번호판으로 검색합니다. 실제 모드는 같은 검색 파라미터로 서버에서 페이지를 조회합니다.
const normalizePlate = (value) => value.replace(/\s/g, '').toUpperCase()
const demoItems = computed(() => props.items.map((item) =>
  item.id === 'violation-demo-1' ? { ...item, plate: loadDemoPlateCorrection() || item.plate } : item,
).filter((item) => normalizePlate(item.plate).includes(normalizePlate(searchPlate.value))))
const total = computed(() => demoMode ? demoItems.value.length : listing.data.value?.pageInfo.totalElements ?? 0)
const totalPages = computed(() => Math.max(1, demoMode ? Math.ceil(total.value / PAGE_SIZE) : listing.data.value?.pageInfo.totalPages ?? 1))
const currentPage = computed(() => Math.min(page.value, totalPages.value))
// 서버에서 목록 제외로 페이지가 줄어들면 존재하는 마지막 페이지를 다시 조회합니다.
watch(listing.data, (data) => {
  if (data && page.value > Math.max(1, data.pageInfo.totalPages)) {
    page.value = Math.max(1, data.pageInfo.totalPages)
    selectedId.value = ''
  }
})
const rows = computed(() =>
  demoMode ? demoItems.value.slice((currentPage.value - 1) * PAGE_SIZE, currentPage.value * PAGE_SIZE)
    : listing.data.value?.items.map((item) => ({
      id: item.violationId, plate: item.plateNumber ?? '—', type: item.violationType,
      vehicleId: item.vehicleId, date: datePart(item.detectedAt),
      status: ({ PENDING: 'required', IN_PROGRESS: 'reviewing', DONE: 'resolved' })[item.reviewStatus] ?? 'required',
      time: displayDateTime(item.detectedAt),
    })) ?? [],
)
const selected = computed(
  () => rows.value.find((item) => item.id === selectedId.value) ?? rows.value[0],
)

// 시각만 들어 있는 기존 시연 자료도 발생일과 합쳐 표시하고, API에서 변환된 KST 일시는 그대로 표시합니다.
function formatDetectionTime({ date, time }) {
  return date && /^\d{2}:\d{2}$/.test(time) ? `${date.replaceAll('-', '.')} ${time}` : time
}

// 출입 기록은 선택한 탐지 건의 상세에서 읽습니다. 목록의 최근 결과를 임의로 연결하지 않습니다.
const detail = useApiQuery(() => !demoMode && selected.value?.id,
  (id, signal) => getData('/biosecurity-violations/' + id, {}, signal))
// 목록과 상세는 같은 번호판과 시설명 필드로 표시합니다.
const selectedPlate = computed(() => detail.data.value?.plateNumber ?? selected.value?.plate)
const selectedVisit = computed(() => demoMode ? selected.value?.visit : detail.data.value?.entryRecord?.facilityName ?? '—')

// 선택한 탐지의 차량 식별자와 KST 발생일을 기존 경로 조회 화면으로 전달합니다.
function openTrack() {
  if (!selected.value || detail.pending.value) return
  const info = detail.data.value
  emit('open-track', {
    id: demoMode ? selected.value.vehicleId : info?.vehicleId ?? info?.entryRecord?.vehicleId ?? selected.value.vehicleId,
    plate: demoMode ? selected.value.plate : info?.plateNumber ?? selected.value.plate,
    date: selected.value.date,
  })
}

function search() {
  searchPlate.value = plateDraft.value.trim()
  changePage(1)
}

function resetSearch() {
  plateDraft.value = ''
  search()
}

function changePage(target) {
  page.value = target
  selectedId.value = ''
}
</script>

<template>
  <div class="vehicle-register vehicle-register--fill-results admin-violations">
    <p class="overview-intro">축산관계시설 출입 차량의 소독 기록과 등록 정보를 연계한 방역 미이행 탐지 결과를 확인합니다.</p>
    <ApiQueryStatus :pending="listing.pending.value" :error="listing.error.value" @retry="listing.retry" />
    <!-- 목록과 별도로 진행되는 요약 조회의 대기와 오류도 확인할 수 있게 합니다. -->
    <ApiQueryStatus :pending="summary.pending.value && !listing.pending.value" :error="summary.error.value" @retry="summary.retry" />

    <!-- 공통 카드와 상태 색으로 탐지 상황을 표시합니다. 상태를 색뿐 아니라 글자로도 구분합니다. -->
    <div
      class="vehicle-register__summary facility-overview__summary"
      aria-label="방역 미이행 탐지 집계"
    >
      <article
        v-for="card in cards"
        :key="card.label"
        class="vehicle-register__card facility-overview__stat"
        :class="'facility-tone--' + card.tone"
      >
        <div>
          <h2>{{ card.label }}</h2>
          <p>
            <strong>{{ card.count == null ? '—' : fmt.format(card.count) }}</strong> 건
          </p>
        </div>
        <div class="facility-overview__symbol">
          <span class="vehicle-register__mark"
            ><component :is="card.icon" aria-hidden="true"
          /></span>
        </div>
      </article>
    </div>

    <div class="admin-violations__middle">
      <section
        class="vehicle-register__card admin-violations__panel"
        aria-labelledby="violation-types-title"
      >
        <h2 id="violation-types-title">탐지 유형별 현황</h2>
        <!-- 유형명과 건수를 행 양끝에 두고, 가운데 열의 막대만 ECharts에서 그립니다. -->
        <div
          class="violation-bars"
          :style="{ '--violation-chart-rows': types.length }"
        >
          <ul class="violation-bars__labels" aria-label="탐지 유형별 건수">
            <li v-for="{ label, count } in types" :key="label">
              <span :title="label">{{ label }}</span>
              <strong>{{ fmt.format(count) }}건</strong>
            </li>
          </ul>
          <DetectionBarChart
            class="violation-bars__chart"
            :option="chartOption"
            aria-hidden="true"
          />
        </div>
      </section>
      <section
        class="vehicle-register__card admin-violations__panel"
        aria-labelledby="violation-detail-title"
      >
        <!-- 선택한 탐지 건의 경로 조회 버튼을 상세정보 제목 오른쪽에 배치합니다. -->
        <header class="flex flex-wrap items-center justify-between gap-2">
          <h2 id="violation-detail-title">탐지 상세정보</h2>
          <button v-if="selected" type="button" class="gps-panel__button admin-violations__track-button"
            :disabled="detail.pending.value" @click="openTrack">
            <Route aria-hidden="true" />차량 이동 경로 조회
          </button>
        </header>
        <ApiQueryStatus :pending="detail.pending.value" :error="detail.error.value" @retry="detail.retry" />
        <!-- 선택한 차량의 탐지 유형은 기존 위험 상태 색으로 강조합니다. -->
        <dl v-if="selected" class="violation-detail">
          <div>
            <dt>차량번호</dt>
            <dd>{{ selectedPlate }}</dd>
          </div>
          <div>
            <dt>탐지 유형</dt>
            <dd :class="{ 'violation-detail__danger': selected.type in VIOLATION_TYPES }">
              {{ typeLabel(selected.type) }}
            </dd>
          </div>
          <div>
            <dt>시설명</dt>
            <dd>{{ selectedVisit }}</dd>
          </div>
        </dl>
        <p v-else>표시할 탐지 내역이 없습니다.</p>
      </section>
    </div>

    <section
      class="vehicle-register__card vehicle-register__results"
      aria-labelledby="violation-results-title"
    >
      <header class="vehicle-register__results-header">
        <h2 id="violation-results-title">
          방역 미이행 탐지 목록 <span>전체 {{ fmt.format(total) }}건</span>
        </h2>
        <!-- 차량 출입 이력 조회와 같은 라벨형 검색 입력과 조회·초기화 버튼을 사용합니다. -->
        <form class="admin-violations__search" role="search" @submit.prevent="search">
          <label
            >차량번호
            <input
              v-model.trim="plateDraft"
              type="search"
              aria-label="탐지 차량번호 검색"
              placeholder="차량번호를 입력하세요."
            />
          </label>
          <div class="vehicle-visits__actions">
            <button class="vehicle-register__submit" type="submit">조회</button>
            <button class="vehicle-visits__reset" type="button" @click="resetSearch">초기화</button>
          </div>
        </form>
      </header>
      <div class="app-grid-body vehicle-register__table">
        <AppDataTable
          :data="rows"
          row-key="id"
          :current-row-key="selected?.id ?? ''"
          aria-label="방역 미이행 탐지 목록"
          empty-text="탐지 내역이 없습니다."
          :row-class-name="({ row }) => (selected?.id === row.id ? 'violation-row--selected is-selected' : '')"
          height="100%"
          clickable
          @row-click="(row) => (selectedId = row.id)"
        >
          <ElTableColumn label="차량번호" min-width="115">
            <template #default="{ row }">
              <span class="app-data-table__primary">{{ row.plate }}</span>
            </template>
          </ElTableColumn>
          <ElTableColumn label="탐지 유형" min-width="170">
            <template #default="{ row }">{{ typeLabel(row.type) }}</template>
          </ElTableColumn>
          <ElTableColumn label="탐지 일시" min-width="145">
            <template #default="{ row }">
              <time>{{ formatDetectionTime(row) }}</time>
            </template>
          </ElTableColumn>
          <ElTableColumn label="확인 상태" width="105">
            <template #default="{ row }">
              <span
                class="facility-overview__badge"
                :class="'facility-tone--' + VIOLATION_STATES[row.status].tone"
                >{{ VIOLATION_STATES[row.status].label }}</span
              >
            </template>
          </ElTableColumn>
        </AppDataTable>
      </div>
      <AppPagination
        :current-page="currentPage"
        :page-count="totalPages"
        :disabled="listing.pending.value"
        label="방역 미이행 목록 페이지"
        @change="changePage"
      />
    </section>
  </div>
</template>
