<!-- 관리자 종합현황 화면 -->

<script setup>
import { computed, defineAsyncComponent, ref } from 'vue'
import {
  ChartNoAxesColumn,
  ChevronRight,
  ClipboardList,
  FileCheck2,
  House,
  List,
  MapPin,
  Satellite,
  ShieldCheck,
  TriangleAlert,
  Truck,
  Warehouse,
  WifiOff,
} from 'lucide-vue-next'
import { ElTableColumn } from 'element-plus'
import { displayDateTime, facilityLabel, timePart } from '../api/operations.js'
import { mapCoordinate } from '../utils/kakaoMaps.js'
import AdminOverviewDemoMap from '../components/AdminOverviewDemoMap.vue'
import AppDataTable from '../components/AppDataTable.vue'
import KakaoMap from '../components/KakaoMap.vue'
import { dailyChange } from '../utils/dailyChange.js'
import { countFacilityStatuses, displayFacilityStatus } from '../utils/facilityStatus.js'

const ConsoleChart = defineAsyncComponent(() => import('../components/ConsoleChart.vue'))

// 종합현황의 상세보기는 콘솔에 메뉴 선택을 알려 기존 업무 화면으로 이동합니다.
const emit = defineEmits(['open-section'])
const props = defineProps({ data: { type: Object, default: null }, loading: Boolean })
// 대시보드가 시연 데이터로 열렸을 때만 정적 지도와 시연용 이동 추이를 표시합니다.
const showDemoVisuals = computed(() => !props.data && !props.loading)

// 시안 재현용 데이터입니다. 전국 관리자 화면에서만 표시하며 서버나 GPS 장비에 연결하지 않습니다.
const sampleIndicators = [
  {
    label: '등록 차량',
    value: '86,247',
    unit: '대',
    change: '▲ 전일 대비 +1,982대 (+2.4%)',
    icon: Truck,
  },
  {
    label: '오늘 출입 차량',
    value: '18,421',
    unit: '대',
    change: '▲ 전일 대비 +1,384대 (+8.1%)',
    icon: ClipboardList,
  },
  {
    label: '소독필증 발급',
    value: '12,683',
    unit: '건',
    change: '▲ 전일 대비 +1,275건 (+11.2%)',
    icon: FileCheck2,
  },
  {
    label: '거점소독시설 (운영)',
    value: '128',
    unit: '개소',
    change: '전체 132개소 (가동률 97.0%)',
    icon: Warehouse,
  },
  {
    label: '방역 미이행 의심',
    value: '27',
    unit: '건',
    change: '▲ 전일 대비 +6건 (+28.6%)',
    icon: TriangleAlert,
  },
]
const sampleFacilityStates = [
  { status: 'normal', name: '정상 운영', count: 529, color: 'green' },
  { status: 'inspection', name: '점검 중', count: 12, color: 'yellow' },
  { status: 'stopped', name: '운영 중단', count: 9, color: 'red' },
]
const sampleVisits = [
  ['2026.12.10 14:28', '83가 9012', '거점소독시설', '홍성 거점소독시설', '완료'],
  ['2026.12.10 14:10', '12가 3456', '거점소독시설', '보령 거점소독시설', '완료'],
  ['2026.12.10 13:47', '91나 5678', '통제초소', '예산 통제초소', '확인중'],
  ['2026.12.10 13:26', '45버 7789', '거점소독시설', '청양 거점소독시설', '완료'],
  ['2026.12.10 13:02', '77거 2468', '통제초소', '공주 통제초소', '완료'],
]

// 시설별 예시 상태를 먼저 정한 뒤 운영 카드, 차트, 지도에서 같은 결과를 사용합니다.
const facilities = computed(() => props.data?.facilityMapMarkers.map((item) => ({
  ...item, status: displayFacilityStatus(item),
})) ?? [])
const hubFacilities = computed(() => facilities.value.filter((item) => item.facilityType === 'DISINFECTION_HUB'))
const checkpoints = computed(() => facilities.value.filter((item) => item.facilityType === 'CHECKPOINT'))

// 집계에는 지도에 표시할 좌표가 없는 시설도 포함합니다.
const indicators = computed(() => {
  // API 로딩 중에는 시연 숫자 대신 빈 스켈레톤 값으로 상단 5개 KPI 카드를 유지합니다.
  if (props.loading) return sampleIndicators.map((item) => ({ ...item, value: '—', change: '전일 대비 —' }))
  if (!props.data) return sampleIndicators
  const { kpi } = props.data
  const hubCount = hubFacilities.value.length
  const operatingHubs = hubFacilities.value.filter((item) => item.status === 'normal').length
  const hubChange = `전체 ${formatNumber(hubCount)}개소 (가동률 ${percent(share(operatingHubs, hubCount))})`
  const values = [
    [kpi.registeredVehicleCount, '전일 대비 —'],
    [kpi.todayEntryCount, kpi.todayEntryDiff],
    [kpi.todayCertificateCount, kpi.todayCertificateDiff],
    [operatingHubs, hubChange],
    [kpi.suspectedViolationCount, kpi.suspectedViolationDiff],
  ]
  return sampleIndicators.map((item, index) => {
    const [value, change] = values[index]
    return { ...item, value: formatNumber(value),
      change: typeof change === 'string' ? change : dailyChange(value, change, item.unit) }
  })
})
const facilityStates = computed(() => {
  if (props.loading) return sampleFacilityStates.map((item) => ({ ...item, count: 0 }))
  if (!props.data) return sampleFacilityStates
  const counts = countFacilityStatuses(facilities.value)
  return sampleFacilityStates.map((item) => ({ ...item, count: counts[item.status] }))
})
const facilityTotal = computed(() => facilityStates.value.reduce((total, { count }) => total + count, 0))
const share = (count, total) => total ? count / total * 100 : 0
const percent = (value) => value.toFixed(1) + '%'
const complianceRate = computed(() => props.loading ? 0 : props.data?.complianceSummary.complianceRate ?? 98.7)
const noncomplianceRate = computed(() => {
  if (props.loading) return 0
  const summary = props.data?.complianceSummary
  return summary ? share(summary.unfulfilledCount, summary.totalCount) : 1.3
})
const gpsTotal = computed(() => props.data ? props.data.gpsSummary.receivingCount + props.data.gpsSummary.noSignalCount : 0)
// 서버가 최신순으로 내려준 이력 중 종합현황 미리보기에는 처음 5건을 표시합니다.
const visits = computed(() => {
  if (props.loading) return []
  if (!props.data) return sampleVisits
  return props.data.recentEntries.slice(0, 5).map((item) => [
    displayDateTime(item.enteredAt), item.plateNumber ?? '—', facilityLabel(item.facilityType),
    item.facilityName, ({ FULFILLED: '완료', UNFULFILLED: '미이행', NEEDS_CHECK: '확인중' })[item.judgment] ?? '—',
    item.entryId,
  ])
})

// 핀 아이콘은 시설 유형을 나타내고, 색상과 툴팁에는 차트에 집계된 운영 상태를 적용합니다.
const points = computed(() => {
  if (props.loading) return []
  return [...hubFacilities.value, ...checkpoints.value].flatMap((item) => {
    const point = mapCoordinate(item)
    const name = item.facilityName ?? item.name
    const status = sampleFacilityStates.find((state) => state.status === item.status)?.name
    return point ? [{
      ...point, id: item.facilityId ?? item.id, label: name, title: status ? `${name} · ${status}` : name,
      tone: item.facilityType === 'CHECKPOINT' ? 'checkpoint' : 'hub', status: item.status,
    }] : []
  })
})

// 통계 지표와 기간을 바꾸면 막대에 표시할 값과 축의 단위가 함께 바뀝니다.
const sampleMetrics = [
  {
    label: '출입 차량 수',
    values: [15842, 16287, 15903, 16418, 17265, 17037, 18421],
    max: 25000,
    unit: '',
  },
  {
    label: '소독필증 발급',
    values: [10540, 10922, 11102, 11514, 12050, 12108, 12683],
    max: 15000,
    unit: '',
  },
  { label: '방역 이행률', values: [97.8, 98.0, 98.1, 98.3, 98.4, 98.6, 98.7], max: 100, unit: '%' },
]
// 5등분 눈금이 소수점 없이 떨어지고 최고 막대 위에 라벨 공간이 남도록 Y축 최댓값을 올립니다.
function niceAxisMax(rawMax) {
  const safe = Math.max(5, rawMax * 1.15)
  const roughStep = safe / 5
  const magnitude = 10 ** Math.floor(Math.log10(roughStep))
  const normalized = roughStep / magnitude
  const factor = [1, 2, 3, 4, 5, 6, 8, 10].find((step) => normalized <= step) ?? 10
  return factor * magnitude * 5
}

const metrics = computed(() => {
  if (props.loading) return sampleMetrics.map((item) => ({ ...item, values: [] }))
  if (!props.data) return sampleMetrics
  const fields = ['entryCount', 'certificateCount', 'complianceRate']
  return sampleMetrics.map((item, index) => {
    const values = props.data.statisticsTrend.map((point) => point[fields[index]])
    return { ...item, values, max: item.unit ? 100 : niceAxisMax(Math.max(0, ...values)) }
  })
})
const metricIndex = ref(0)
const period = ref(7)
const metric = computed(() => metrics.value[metricIndex.value])
const bars = computed(() =>
  metric.value.values
    .map((value, index) => ({
      value,
      label: props.data?.statisticsTrend[index].date.slice(5).replace('-', '/') ?? '12/' + String(index + 4).padStart(2, '0'),
    }))
    .slice(-period.value),
)
const formatNumber = (value) => new Intl.NumberFormat('ko-KR').format(value)
const chartText = { color: 'var(--auth-label)', fontSize: 11 }
const valueGrid = { show: true, lineStyle: { color: 'var(--overview-line)' } }

// 기간이나 지표 선택이 바뀌면 막대, 축, 숫자 라벨을 같은 데이터로 갱신합니다.
const statsOption = computed(() => {
  const formatValue = (value) => formatNumber(value) + metric.value.unit
  return {
    animation: false,
    textStyle: chartText,
    // 좁은 카드에서 막대 라벨이 겹치면 툴팁으로 원래 수치를 확인할 수 있습니다.
    tooltip: { trigger: 'axis', confine: true, valueFormatter: formatValue },
    grid: { left: 46, right: 8, top: 24, bottom: 20 },
    xAxis: {
      type: 'category',
      data: bars.value.map(({ label }) => label),
      axisTick: { show: false },
      axisLabel: { interval: 'auto', hideOverlap: true, fontSize: 11 },
    },
    yAxis: {
      type: 'value',
      max: metric.value.max,
      interval: metric.value.max / 5,
      axisLabel: { formatter: formatValue, fontSize: 10 },
      splitLine: valueGrid,
    },
    series: [{
      type: 'bar',
      barCategoryGap: '8%',
      data: bars.value.map(({ value }, index) => ({
        value,
        itemStyle: {
          color: index === bars.value.length - 1 ? 'var(--status-normal)' : 'var(--chart-1)',
        },
      })),
      itemStyle: { borderRadius: [4, 4, 0, 0] },
      labelLayout: { hideOverlap: true },
      label: {
        show: true,
        position: 'top',
        distance: 6,
        color: chartText.color,
        fontWeight: 700,
        formatter: ({ value }) => formatValue(value),
      },
    }],
  }
})

// 도넛의 색과 범례에 같은 팔레트와 집계 건수를 사용합니다.
const facilityOption = computed(() => ({
  animation: false,
  series: [{
    type: 'pie',
    radius: ['76%', '98%'],
    label: { show: false },
    silent: true,
    data: facilityTotal.value ? facilityStates.value.map(({ name, count, color }) => ({
      name,
      value: count,
      itemStyle: { color: 'var(--overview-' + color + ')' },
    })) : [{ value: 1, itemStyle: { color: 'var(--overview-line)' } }],
  }],
}))

const complianceOption = computed(() => ({
  animation: false,
  grid: { left: 0, right: 0, top: 0, bottom: 0, outerBoundsMode: 'none' },
  xAxis: { type: 'value', show: false, max: 100 },
  yAxis: { type: 'category', show: false, data: ['방역 이행률'] },
  series: [
    { type: 'bar', stack: 'rate', data: [complianceRate.value], itemStyle: { color: 'var(--status-normal)' }, silent: true },
    { type: 'bar', stack: 'rate', data: [noncomplianceRate.value], itemStyle: { color: 'var(--status-unknown)' }, silent: true },
  ].map((series) => ({ ...series, barWidth: '100%' })),
}))

// 같은 선, 채움, 눈금과 최신 값 강조를 사용하고, API에서는 서버 측정 시간과 건수로 축을 구성합니다.
const demoGpsTrend = [[6, 9318], [7.3, 12045], [8.6, 13409], [9.9, 14545], [11.3, 14545], [12.6, 16591], [14, 18421]]
const liveGpsTrend = computed(() => props.data?.gpsTrend ?? [])
const gpsOption = computed(() => {
  const demo = showDemoVisuals.value
  const values = demo ? demoGpsTrend.map((point) => point[1]) : liveGpsTrend.value.map((point) => point.drivingCount)
  const yMax = demo ? 25000 : niceAxisMax(Math.max(0, ...values))
  return {
    animation: false,
    textStyle: { ...chartText, fontSize: 14 },
    grid: { left: 48, right: 24, top: 16, bottom: 24 },
    xAxis: demo ? {
      type: 'value',
      min: 6,
      max: 14,
      interval: 2,
      axisTick: { show: false },
      axisLabel: { formatter: (value) => String(value).padStart(2, '0') + '시' },
      splitLine: { show: false },
    } : {
      type: 'category',
      boundaryGap: false,
      data: liveGpsTrend.value.map((point) => timePart(point.measuredAt)),
      axisTick: { show: false },
      axisLabel: { interval: 'auto', hideOverlap: true },
      splitLine: { show: false },
    },
    yAxis: {
      type: 'value',
      max: yMax,
      interval: yMax / 5,
      splitLine: valueGrid,
      axisLabel: { formatter: (value, index) => index === 0 || index % 2 === 1 ? formatNumber(value) : '' },
    },
    series: [{
      type: 'line',
      symbol: 'emptyCircle',
      symbolSize: 8,
      lineStyle: { color: 'var(--chart-4)' },
      itemStyle: { color: 'var(--chart-4)' },
      areaStyle: { color: 'var(--info-bg)', opacity: 1 },
      data: values.map((count, index) => ({
        value: demo ? demoGpsTrend[index] : count,
        symbol: demo && index === 5 ? 'none' : 'emptyCircle',
        label: {
          show: index === values.length - 1,
          position: 'top',
          color: 'var(--overview-green)',
          fontWeight: 800,
          formatter: () => formatNumber(count),
        },
      })),
    }],
  }
})
</script>

<template>
  <div class="admin-overview">
    <!-- 반복되는 요약 카드에 같은 구조를 쓰고 제목, 수치, 아이콘만 바꿉니다. -->
    <div class="overview-kpis" aria-label="주요 집계">
      <article
        v-for="(item, index) in indicators"
        :key="item.label"
        class="overview-card overview-kpi"
        :class="{ 'overview-kpi--alert': index === 4 }"
      >
        <h2><component :is="item.icon" aria-hidden="true" />{{ item.label }}</h2>
        <div class="overview-kpi__number">
          <strong>{{ item.value }}</strong> {{ item.unit }}
        </div>
        <span class="overview-kpi__icon" aria-hidden="true"><component :is="item.icon" /></span>
        <p :class="{ 'overview-kpi__neutral': index === 3 }">{{ item.change }}</p>
      </article>
    </div>

    <div class="overview-middle">
      <div class="overview-facility-stack">
        <section class="overview-card">
          <header class="overview-card__header">
            <h2><Warehouse aria-hidden="true" />방역시설 운영 현황</h2>
            <button type="button" @click="emit('open-section', '거점 소독시설 현황')">
              상세보기 <ChevronRight />
            </button>
          </header>
          <div class="overview-facilities">
            <div class="overview-donut" :aria-label="loading ? '시설 집계 대기 중' : '전체 시설 ' + facilityTotal + '개소'">
              <ConsoleChart class="overview-donut__chart" :option="facilityOption" aria-hidden="true" />
              <!-- 좁은 도넛 안에서도 전체 개소가 두 줄로 모여 보이도록 합니다. -->
              <div class="overview-donut__center">
                <span>전체</span>
                <strong>{{ loading ? '—' : facilityTotal }}<small>개소</small></strong>
              </div>
            </div>
            <ul class="overview-legend">
              <li v-for="state in facilityStates" :key="state.name">
                <span class="overview-legend__label">
                  <span class="overview-dot" :class="'overview-dot--' + state.color"></span>{{ state.name }}
                </span>
                <strong>{{ loading ? '—' : state.count }}개소 <small>({{ loading ? '—' : percent(share(state.count, facilityTotal)) }})</small></strong>
              </li>
            </ul>
          </div>
        </section>

        <section class="overview-card">
          <header class="overview-card__header">
            <h2><ShieldCheck aria-hidden="true" />방역 이행률 현황</h2>
            <button type="button" @click="emit('open-section', '방역 미이행 탐지')">
              상세보기 <ChevronRight />
            </button>
          </header>
          <div class="overview-compliance">
            <div class="overview-compliance__bar">
              <ConsoleChart class="overview-compliance__chart" :option="complianceOption" aria-hidden="true" />
              <span>▸ 방역 이행 {{ loading ? '—' : percent(complianceRate) }}</span><span>미이행 {{ loading ? '—' : percent(noncomplianceRate) }}</span>
            </div>
            <dl class="overview-split">
              <div>
                <dt>이행 차량</dt>
                <dd>{{ data ? formatNumber(data.complianceSummary.fulfilledCount) : loading ? '—' : '85,111' }} <small>대</small></dd>
              </div>
              <div>
                <dt>미이행 차량</dt>
                <dd>{{ data ? formatNumber(data.complianceSummary.unfulfilledCount) : loading ? '—' : '1,136' }} <small>대</small></dd>
              </div>
            </dl>
          </div>
        </section>
      </div>

      <section class="overview-card overview-map">
        <header class="overview-card__header">
          <h2><MapPin aria-hidden="true" />전국 방역시설 현황</h2>
        </header>
        <div class="overview-map__body">
          <div class="overview-map__drawing">
            <AdminOverviewDemoMap v-if="showDemoVisuals" />
            <KakaoMap v-else label="전국 방역시설 위치 지도" :markers="points" facility-markers />
          </div>
          <dl class="overview-map__count">
            <div>
              <dt><House class="overview-map__pin" aria-hidden="true" />거점소독시설</dt>
              <dd>{{ data ? hubFacilities.length : loading ? '—' : 128 }} <small>개소</small></dd>
            </div>
            <div>
              <dt><MapPin class="overview-map__pin--blue" aria-hidden="true" />통제초소</dt>
              <dd>{{ data ? checkpoints.length : loading ? '—' : 412 }} <small>개소</small></dd>
            </div>
            <div>
              <dt>전체</dt>
              <dd>{{ data ? facilityTotal : loading ? '—' : 550 }} <small>개소</small></dd>
            </div>
          </dl>
        </div>
      </section>

      <section class="overview-card overview-gps">
        <header class="overview-card__header">
          <h2><Satellite aria-hidden="true" />차량/GPS 이동 관제 현황</h2>
          <button type="button" @click="emit('open-section', '실시간 GPS 관제')">
            상세보기 <ChevronRight />
          </button>
        </header>
        <dl class="overview-split overview-gps__counts">
          <div>
            <dt><MapPin aria-hidden="true" /> GPS 수신 차량</dt>
            <dd>{{ data ? formatNumber(data.gpsSummary.receivingCount) : loading ? '—' : '84,632' }} <small>대 ({{ data ? percent(share(data.gpsSummary.receivingCount, gpsTotal)) : loading ? '—' : '98.1%' }})</small></dd>
          </div>
          <div>
            <dt><WifiOff aria-hidden="true" /> GPS 미수신 차량</dt>
            <dd>{{ data ? formatNumber(data.gpsSummary.noSignalCount) : loading ? '—' : '1,615' }} <small>대 ({{ data ? percent(share(data.gpsSummary.noSignalCount, gpsTotal)) : loading ? '—' : '1.9%' }})</small></dd>
          </div>
        </dl>
        <div class="overview-gps__chart">
          <h3>실시간 이동 차량 추이</h3>
          <ConsoleChart
            v-if="showDemoVisuals || liveGpsTrend.length"
            class="overview-gps__trend"
            :option="gpsOption"
            aria-label="최근 시간대별 이동 차량 수 그래프"
          />
          <p v-else class="overview-gps__empty">{{ loading ? '—' : '시간대별 GPS 추이 데이터가 없습니다.' }}</p>
        </div>
      </section>
    </div>

    <!-- 알림 카드는 본문에서 제외합니다. 남은 두 카드가 아래 행을 채웁니다. -->
    <div class="overview-bottom">
      <section class="overview-card">
        <header class="overview-card__header">
          <h2><ChartNoAxesColumn aria-hidden="true" />방역 통계</h2>
          <label class="overview-period"
            >기간
            <select v-model.number="period" aria-label="통계 기간">
              <option :value="7">최근 7일</option>
              <option :value="3">최근 3일</option>
            </select>
          </label>
        </header>
        <div class="overview-stats">
          <div class="overview-stat-controls" aria-label="통계 지표">
            <button
              v-for="(item, index) in metrics"
              :key="item.label"
              type="button"
              :aria-pressed="metricIndex === index"
              @click="metricIndex = index"
            >
              {{ item.label }}
            </button>
          </div>
          <ConsoleChart class="overview-bars overview-stats__chart" :option="statsOption" :aria-label="metric.label" />
        </div>
      </section>

      <section class="overview-card">
        <header class="overview-card__header">
          <h2><List aria-hidden="true" />최근 차량 출입 이력</h2>
          <button type="button" @click="emit('open-section', '차량 출입 이력 조회')">
            전체보기 <ChevronRight />
          </button>
        </header>
        <div class="overview-table overview-table--compact">
          <AppDataTable
            :data="visits.map(([time, plate, facility, name, status, id]) => ({ id: id ?? plate, time, plate, facility, name, status }))"
            row-key="id"
            aria-label="최근 차량 출입 이력"
            empty-text="최근 출입 이력이 없습니다."
          >
            <!-- 날짜와 시간이 한 줄에 들어갈 폭을 우선 확보합니다. -->
            <ElTableColumn prop="time" label="발생시각" width="116" class-name="overview-table__date" show-overflow-tooltip />
            <ElTableColumn prop="plate" label="차량번호" min-width="75" show-overflow-tooltip />
            <ElTableColumn prop="facility" label="시설구분" min-width="76" show-overflow-tooltip />
            <ElTableColumn label="시설명" min-width="78" show-overflow-tooltip>
              <template #default="{ row }">
                <span :title="row.name">{{ row.name }}</span>
              </template>
            </ElTableColumn>
            <ElTableColumn label="소독 여부" width="69">
              <template #default="{ row }">
                <span
                  class="overview-status"
                  :class="{ 'overview-status--pending': row.status !== '완료' }"
                  >{{ row.status }}</span
                >
              </template>
            </ElTableColumn>
          </AppDataTable>
        </div>
      </section>
    </div>
  </div>
</template>
