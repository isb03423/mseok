<!-- 관리자의 방역미이행탐지 화면 -->

<script setup>
import { computed, defineAsyncComponent, ref } from 'vue'
import { ClipboardCheck, TriangleAlert, Truck } from 'lucide-vue-next'
import { ElTableColumn } from 'element-plus'
import { ADMIN_VIOLATIONS, VIOLATION_STATES, VIOLATION_TYPES } from '../api/adminViolationDemo.js'
import { isDemoMode } from '../api/client.js'
import { displayDateTime, getData, violationLabels } from '../api/operations.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import ApiQueryStatus from '../components/ApiQueryStatus.vue'
import AppDataTable from '../components/AppDataTable.vue'
import AppPagination from '../components/AppPagination.vue'

const DetectionBarChart = defineAsyncComponent(() => import('../components/ConsoleChart.vue'))

// 화면 시연 자료를 기본값으로 쓰되, 추후 같은 구조의 응답을 넘기면 집계와 목록을 함께 갱신합니다.
const props = defineProps({ items: { type: Array, default: () => ADMIN_VIOLATIONS } })
// 머리글과 본문 7행을 배치해 첨부 화면의 표 높이에서 행 간격이 과하게 늘어나지 않게 합니다.
const PAGE_SIZE = 7
const page = ref(1)
const selectedId = ref('')
const demoMode = isDemoMode();
const fmt = new Intl.NumberFormat('ko-KR');
const listing = useApiQuery(() => !demoMode && ({ page: page.value - 1, size: PAGE_SIZE }),
  (params, signal) => getData('/biosecurity-violations', params, signal))
const summary = useApiQuery(() => !demoMode, (_, signal) =>
  getData('/admin/biosecurity-violations/summary', {}, signal))
const typeLabel = (code) => VIOLATION_TYPES[code]?.label ?? violationLabels[code] ?? code ?? '—'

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
    label: '확인 완료',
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
const types = computed(() =>
  !demoMode ? summary.data.value?.byType ?? [] : Object.entries(VIOLATION_TYPES).map(([id, type]) => ({
    label: type.label,
    count: props.items.filter((item) => item.type === id).length,
  })),
)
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
const total = computed(() => demoMode ? props.items.length : listing.data.value?.pageInfo.totalElements ?? 0)
const totalPages = computed(() => Math.max(1, demoMode ? Math.ceil(total.value / PAGE_SIZE) : listing.data.value?.pageInfo.totalPages ?? 1))
const currentPage = computed(() => Math.min(page.value, totalPages.value))
const rows = computed(() =>
  demoMode ? props.items.slice((currentPage.value - 1) * PAGE_SIZE, currentPage.value * PAGE_SIZE)
    : listing.data.value?.items.map((item) => ({
      id: item.violationId, plate: item.plateNumber ?? '—', type: item.violationType,
      status: ({ PENDING: 'required', IN_PROGRESS: 'reviewing', DONE: 'resolved' })[item.reviewStatus] ?? 'required',
      time: displayDateTime(item.detectedAt),
    })) ?? [],
)
const selected = computed(
  () => rows.value.find((item) => item.id === selectedId.value) ?? rows.value[0],
)
// 출입과 소독 시각은 선택한 탐지 건의 상세에서 읽습니다. 목록의 최근 결과를 임의로 연결하지 않습니다.
const detail = useApiQuery(() => !demoMode && selected.value?.id,
  (id, signal) => getData('/biosecurity-violations/' + id, {}, signal))

function changePage(target) {
  page.value = target
  selectedId.value = ''
}
</script>

<template>
  <div class="vehicle-register vehicle-register--fill-results admin-violations">
    <p class="overview-intro">소독·출입·이동 기록을 연계하여 방역 미이행 의심 사례를 확인합니다.</p>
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
              <span>{{ label }}</span>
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
        <h2 id="violation-detail-title">탐지 상세정보</h2>
        <ApiQueryStatus :pending="detail.pending.value" :error="detail.error.value" @retry="detail.retry" />
        <!-- 목록에서 선택한 한 건의 차량과 연계 기록을 보여 줍니다. -->
        <dl v-if="selected" class="violation-detail">
          <div>
            <dt>대상 차량</dt>
            <dd>{{ selected.plate }}</dd>
          </div>
          <div>
            <dt>탐지 유형</dt>
            <dd>{{ typeLabel(selected.type) }}</dd>
          </div>
          <div>
            <dt>출입 기록</dt>
            <dd>{{ demoMode ? selected.visit : detail.data.value?.entryRecord?.facilityName ?? '—' }}</dd>
          </div>
          <div>
            <dt>소독 기록</dt>
            <dd :class="{ 'violation-detail__missing': selected.record === '연계 기록 없음' }">
              {{ demoMode ? selected.record : displayDateTime(detail.data.value?.latestDisinfectionAt) }}
            </dd>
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
      </header>
      <div class="vehicle-register__table">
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
          <ElTableColumn label="탐지 사유" min-width="170">
            <template #default="{ row }">{{ typeLabel(row.type) }}</template>
          </ElTableColumn>
          <ElTableColumn label="발생 시각" min-width="145">
            <template #default="{ row }">
              <time>{{ row.time }}</time>
            </template>
          </ElTableColumn>
          <ElTableColumn label="상태" width="105">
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
