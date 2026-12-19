<!-- 관리자의 방역통계 -->

<script setup>
import { computed, ref } from 'vue'
import { RotateCcw } from 'lucide-vue-next'
import {
  BIOSECURITY_PERIODS,
  BIOSECURITY_REGIONS,
  BIOSECURITY_STATS,
} from '../api/adminBiosecurityStatsDemo.js'
import { DISTRICTS_BY_PROVINCE, shortProvinceName } from '../constants/koreanDistricts.js'
import { isDemoMode } from '../api/client.js'
import { datePart, getData } from '../api/operations.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import ApiQueryStatus from '../components/ApiQueryStatus.vue'
import ConsoleChart from '../components/ConsoleChart.vue'

// 실제 응답을 받을 때도 기간별 자료를 같은 구조로 넘기면 작업 화면 전체가 함께 갱신됩니다.
const props = defineProps({ data: { type: Object, default: () => BIOSECURITY_STATS } })
const period = ref('monthly')
const region = ref('')
const demoMode = isDemoMode()
const provinces = Object.keys(DISTRICTS_BY_PROVINCE)
const provinceAliases = new Map(BIOSECURITY_REGIONS.map(({ name, province }) => [name, province]))
const formatNumber = new Intl.NumberFormat('ko-KR')
const fmt = (value) => formatNumber.format(value)
const fmtRate = (value) => value.toFixed(1) + '%'
const periodLabel = computed(
  () => BIOSECURITY_PERIODS.find((item) => item.id === period.value).label,
)
// 시연처럼 일·주별 7개 구간, 월별 12개 구간을 실제 KST 조회 기간으로 요청합니다.
function statisticsRange(granularity) {
  const toDate = datePart(new Date())
  const from = new Date(toDate + 'T00:00:00Z')
  if (granularity === 'monthly') {
    from.setUTCDate(1)
    from.setUTCMonth(from.getUTCMonth() - 11)
  } else if (granularity === 'weekly') {
    const daysSinceMonday = (from.getUTCDay() + 6) % 7
    from.setUTCDate(from.getUTCDate() - daysSinceMonday - 42)
  } else {
    from.setUTCDate(from.getUTCDate() - 6)
  }
  return { fromDate: from.toISOString().slice(0, 10), toDate }
}

const report = useApiQuery(() => !demoMode && ({
  granularity: period.value.toUpperCase(), region: shortProvinceName(region.value),
  ...statisticsRange(period.value),
}), (params, signal) => getData('/admin/biosecurity-statistics', params, signal))

function summarize(rows) {
  return rows.reduce(
    (sum, row) => ({
      entries: sum.entries + row.entries,
      certificates: sum.certificates + row.certificates,
      completed: sum.completed + row.completed,
      pending: sum.pending + row.pending,
      suspected: sum.suspected + row.suspected,
    }),
    { entries: 0, certificates: 0, completed: 0, pending: 0, suspected: 0 },
  )
}

function percentage(value, total) {
  return total ? (value / total) * 100 : 0
}

function compliance(row) {
  return row.rate ?? percentage(row.completed, row.completed + row.pending + row.suspected)
}

// 선택 지역을 먼저 걸러낸 뒤, 같은 기간 자료에서 추이 차트와 가장 최근의 요약·지역 표를 만듭니다.
const records = computed(() => props.data[period.value] ?? [])
const provinceOf = (row) => row.province ?? provinceAliases.get(row.name) ?? row.name
const filteredRows = (rows) =>
  region.value ? rows.filter((row) => provinceOf(row) === region.value) : rows
// 자료가 없는 시·도는 0건이나 0%로 표시하지 않고 빈 상태를 안내합니다.
const hasRegionData = computed(() =>
  demoMode ? records.value.some((record) => filteredRows(record.regions).length)
    : Boolean(report.data.value?.kpi.entryCount || report.data.value?.kpi.certificateCount),
)
// API 응답이 비어 있거나 실패해도 같은 통계 카드와 지역 표의 틀을 유지합니다.
const showStatsBody = computed(() => !demoMode || hasRegionData.value)
const waitingForData = computed(() => !demoMode && !report.data.value)
const trend = computed(() =>
  !demoMode ? report.data.value?.periodTrend.map((point) => ({
    label: point.period, entries: point.entryCount, certificates: point.certificateCount, rate: point.complianceRate,
  })) ?? [] : records.value.map((record) => ({
    label: record.label,
    ...summarize(filteredRows(record.regions)),
  })),
)
const latestRegions = computed(() => filteredRows(records.value.at(-1)?.regions ?? []))
// 시·도는 한 행씩 표시하고, 세로로 길어지지 않도록 여섯 지역씩 가로로 나눕니다.
const regionalGroups = computed(() => {
  const latestByProvince = new Map(latestRegions.value.map((row) => [provinceOf(row), row]))
  const serverRows = report.data.value?.regionStats.map((item) => ({
    province: item.region, row: { entries: item.entryCount, certificates: item.certificateCount, rate: item.complianceRate },
  })) ?? []
  const rows = !demoMode && serverRows.length ? serverRows : (region.value ? [region.value] : provinces).map((province) => ({
    province,
    row: demoMode ? latestByProvince.get(province) : undefined,
  }))
  const groupSize = 6
  return Array.from({ length: Math.ceil(rows.length / groupSize) }, (_, index) =>
    rows.slice(index * groupSize, (index + 1) * groupSize),
  )
})
const latest = computed(() => {
  if (demoMode) return summarize(latestRegions.value)
  const data = report.data.value
  if (!data) return { entries: 0, certificates: 0, completed: 0, pending: 0, suspected: 0, rate: 0 }
  return {
    entries: data.kpi.entryCount, certificates: data.kpi.certificateCount, rate: data.kpi.complianceRate,
    completed: data.complianceBreakdown.fulfilledCount, pending: data.complianceBreakdown.needsCheckCount,
    suspected: data.kpi.suspectedCount, unfulfilled: data.complianceBreakdown.unfulfilledCount,
  }
})
const latestLabel = computed(() => demoMode ? records.value.at(-1)?.label ?? '' : periodLabel.value)

const kpis = computed(() => {
  const loadingEmpty = waitingForData.value
  return [
    { label: '차량 출입', value: loadingEmpty ? '—' : fmt(latest.value.entries), unit: '건' },
    { label: '소독필증 발급', value: loadingEmpty ? '—' : fmt(latest.value.certificates), unit: '건' },
    { label: '방역 이행률', value: loadingEmpty ? '—' : compliance(latest.value).toFixed(1), unit: '%' },
    { label: '미이행 의심', value: loadingEmpty ? '—' : fmt(latest.value.suspected), unit: '건', alert: true },
  ]
})
const donutSlices = computed(() => {
  const { completed, pending, suspected, unfulfilled = suspected } = latest.value
  const total = completed + pending + unfulfilled
  return [
    { label: '이행 완료', tone: 'complete', rate: percentage(completed, total) },
    { label: '확인 중', tone: 'pending', rate: percentage(pending, total) },
    { label: '미이행 의심', tone: 'suspected', rate: percentage(unfulfilled, total) },
  ]
})

// 기간과 지역에 따라 축, 그래프, 수치 라벨이 같은 집계를 사용합니다.
const tooltipStyle = {
  confine: true,
  backgroundColor: 'var(--auth-surface)',
  borderColor: 'var(--auth-border)',
  textStyle: { color: 'var(--auth-label)' },
}
// 축은 시연과 같은 간결한 날짜 형식으로 표시하고 툴팁에는 서버의 전체 기간을 유지합니다.
function axisPeriodLabel(value) {
  if (/^\d{4}-\d{2}$/.test(value)) return Number(value.slice(5)) + '월'
  if (/^\d{4}-\d{2}-\d{2}$/.test(value)) return value.slice(5).replace('-', '/')
  return value
}

const axesOption = computed(() => ({
  animation: false,
  textStyle: { color: 'var(--auth-label)' },
  grid: { left: 72, right: 18, top: 32, bottom: 24 },
  tooltip: { trigger: 'axis', ...tooltipStyle },
  xAxis: {
    type: 'category',
    data: trend.value.map((row) => row.label),
    axisLabel: { interval: 'auto', hideOverlap: true, formatter: axisPeriodLabel },
    axisTick: { show: false },
  },
}))
const valueAxis = {
  type: 'value',
  splitLine: { lineStyle: { color: 'var(--overview-line)' } },
}
const valueLabel = (formatter) => ({
  show: true,
  position: 'top',
  color: 'var(--auth-label)',
  fontSize: 10,
  fontWeight: 700,
  formatter: ({ value }) => formatter(value),
})

const barOption = computed(() => {
  // 막대가 8개 이하이면 두 시리즈 라벨을 같은 높이에 맞춰 0이나 유사 수치가 어긋나 보이지 않게 합니다.
  const dense = trend.value.length > 8
  return {
    ...axesOption.value,
    tooltip: { ...axesOption.value.tooltip, valueFormatter: (value) => fmt(value) + '건' },
    yAxis: { ...valueAxis, axisLabel: { formatter: fmt } },
    series: [
      { name: '차량 출입', key: 'entries' },
      { name: '소독필증 발급', key: 'certificates' },
    ].map(({ name, key }, index) => ({
      name,
      type: 'bar',
      data: trend.value.map((row) => row[key]),
      barMaxWidth: 32,
      itemStyle: { color: 'var(--stats-' + key + ')' },
      labelLayout: { hideOverlap: true },
      label: {
        ...valueLabel(fmt),
        color: 'var(--stats-' + key + ')',
        distance: dense ? (index === 0 ? 14 : 4) : 5,
      },
    })),
  }
})

// 이행률 최솟값에 맞춰 100%까지 4등분되는 눈금 간격을 사용해 90%·100% 라벨 겹침을 방지합니다.
const rateAxisRange = computed(() => {
  const lowest = trend.value.length ? Math.min(100, ...trend.value.map(compliance)) : 0
  if (lowest >= 96) return { min: 96, max: 100, interval: 1 }
  if (lowest >= 80) return { min: 80, max: 100, interval: 5 }
  return { min: 0, max: 100, interval: 25 }
})

const rateOption = computed(() => ({
  ...axesOption.value,
  yAxis: {
    ...valueAxis,
    ...rateAxisRange.value,
    axisLabel: { formatter: fmtRate },
  },
  tooltip: { ...axesOption.value.tooltip, valueFormatter: fmtRate },
  series: [
    {
      name: '방역 이행률',
      type: 'line',
      data: trend.value.map(compliance),
      itemStyle: { color: 'var(--stats-complete)' },
      symbolSize: 7,
      labelLayout: { hideOverlap: true },
      label: valueLabel(fmtRate),
    },
  ],
}))

// 도넛과 범례의 수치를 일치시키고 판정 건수가 없으면 회색 고리를 표시합니다.
const donutOption = computed(() => {
  const data = donutSlices.value.map(({ label, tone, rate }) => ({
    name: label,
    value: rate,
    itemStyle: { color: 'var(--stats-' + tone + ')' },
  }))
  return {
    animation: false,
    tooltip: { trigger: 'item', ...tooltipStyle, valueFormatter: fmtRate },
    series: [
      {
        type: 'pie',
        radius: ['76%', '100%'],
        label: { show: false },
        data: data.some(({ value }) => value > 0)
          ? data
          : [{ value: 1, itemStyle: { color: 'var(--overview-line)' }, tooltip: { show: false } }],
      },
    ],
  }
})
</script>

<template>
  <div class="admin-overview biosecurity-stats">
    <p class="overview-intro">
      전국 축산관계차량의 출입, 소독, 방역 이행 현황을 종합적으로 분석합니다.
    </p>

    <!-- 기간 탭은 선택 상태를 aria-pressed로 알려 주고, 지역 버튼은 전체 선택으로 되돌립니다. -->
    <div class="overview-card biosecurity-stats__controls">
      <div class="biosecurity-stats__periods" role="group" aria-label="통계 집계 단위">
        <button
          v-for="item in BIOSECURITY_PERIODS"
          :key="item.id"
          type="button"
          :aria-pressed="period === item.id"
          @click="period = item.id"
        >
          {{ item.label }}
        </button>
      </div>
      <div class="biosecurity-stats__region">
        <select v-model="region" aria-label="통계 시·도">
          <option value="">전체 시·도</option>
          <option v-for="province in provinces" :key="province">{{ province }}</option>
        </select>
        <button type="button" aria-label="전체 시·도로 초기화" :disabled="!region" @click="region = ''">
          <RotateCcw aria-hidden="true" />초기화
        </button>
      </div>
    </div>

    <!-- 최신 집계 구간의 네 지표를 표시합니다. 막대와 선은 그 구간까지의 전체 추이를 그립니다. -->
    <ApiQueryStatus :pending="report.pending.value" :error="report.error.value" @retry="report.retry" />
    <p v-if="!hasRegionData && !report.pending.value && !report.error.value" class="biosecurity-stats__empty" :class="demoMode ? 'overview-card' : 'biosecurity-stats__empty--inline'" role="status">
      선택한 조건의 방역통계 데이터가 없습니다.
    </p>
    <div v-if="showStatsBody" class="biosecurity-stats__kpis" :aria-label="'요약 집계 ' + latestLabel">
      <article
        v-for="item in kpis"
        :key="item.label"
        class="overview-card overview-kpi"
        :class="{ 'overview-kpi--alert': item.alert }"
      >
        <h2>{{ item.label }}</h2>
        <div class="overview-kpi__number">
          <strong>{{ item.value }}</strong> {{ item.unit }}
        </div>
      </article>
    </div>

    <div v-if="showStatsBody" class="biosecurity-stats__row biosecurity-stats__row--top">
      <section class="overview-card">
        <header class="overview-card__header">
          <h2>{{ periodLabel }} 차량 출입 및 소독필증 발급 추이</h2>
        </header>
        <!-- 월별에도 두 수치가 겹치지 않도록 기간별로 두 줄을 두고 막대와 같은 색으로 표시합니다. -->
        <div class="biosecurity-stats__chart">
          <ConsoleChart
            class="biosecurity-stats__responsive-chart"
            :option="barOption"
            :aria-label="periodLabel + ' 차량 출입 및 소독필증 발급 추이'"
          />
          <div class="biosecurity-stats__bar-legend">
            <span>차량 출입</span><span>소독필증 발급</span>
          </div>
        </div>
      </section>

      <section class="overview-card">
        <header class="overview-card__header"><h2>방역 이행률</h2></header>
        <div class="biosecurity-stats__compliance">
          <div class="biosecurity-stats__donut">
            <ConsoleChart
              class="biosecurity-stats__donut-chart"
              :option="donutOption"
              aria-hidden="true"
            />
            <div class="biosecurity-stats__donut-center">
              <strong>{{ waitingForData ? '—' : fmtRate(compliance(latest)) }}</strong
              ><span>이행률</span>
            </div>
          </div>
          <ul class="biosecurity-stats__donut-legend">
            <li
              v-for="slice in donutSlices"
              :key="slice.tone"
              :class="'biosecurity-tone--' + slice.tone"
            >
              <i aria-hidden="true"></i><span>{{ slice.label }}</span
              ><strong>{{ waitingForData ? '—' : fmtRate(slice.rate) }}</strong>
            </li>
          </ul>
        </div>
      </section>
    </div>

    <div v-if="showStatsBody" class="biosecurity-stats__row biosecurity-stats__row--bottom">
      <section class="overview-card">
        <header class="overview-card__header"><h2>지역별 방역 현황</h2></header>
        <div
          class="overview-table biosecurity-stats__table"
          tabindex="0"
          role="region"
          aria-label="지역별 방역 현황"
        >
          <table
            v-for="(group, index) in regionalGroups"
            :key="group[0].province"
            :aria-label="`지역별 방역 현황 ${index + 1}, 대시는 자료 없음`"
          >
            <thead>
              <tr>
                <th scope="col">지역</th>
                <th scope="col">출입 건수</th>
                <th scope="col">소독필증</th>
                <th scope="col">이행률</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="{ province, row } in group" :key="province">
                <th scope="row">{{ province }}</th>
                <td>{{ row ? fmt(row.entries) : '–' }}</td>
                <td>{{ row ? fmt(row.certificates) : '–' }}</td>
                <td>
                  <strong v-if="row">{{ fmtRate(compliance(row)) }}</strong>
                  <span v-else>–</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <section class="overview-card">
        <header class="overview-card__header"><h2>방역 이행률 추이</h2></header>
        <!-- 선과 각 점에는 같은 이행률 계산식을 적용합니다. 마우스를 점에 올리면 해당 시점의 수치를 볼 수 있습니다. -->
        <div class="biosecurity-stats__chart">
          <ConsoleChart
            class="biosecurity-stats__responsive-chart"
            :option="rateOption"
            :aria-label="periodLabel + ' 방역 이행률 추이'"
          />
        </div>
      </section>
    </div>
  </div>
</template>
