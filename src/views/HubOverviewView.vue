<!-- 거점소독시설 관리자 종합현황 화면 -->

<script setup>
import { computed, defineAsyncComponent } from 'vue'
import {
  ChevronRight,
  FileCheck2,
  List,
  ScanLine,
  Settings,
  ShieldCheck,
  Target,
  TrendingUp,
  TriangleAlert,
  Truck,
} from 'lucide-vue-next'
import { ElTableColumn } from 'element-plus'
import { HUB_OVERVIEW } from '../api/hubOverviewDemo.js'
import ApiQueryStatus from '../components/ApiQueryStatus.vue'
import AppDataTable from '../components/AppDataTable.vue'

const ConsoleChart = defineAsyncComponent(() => import('../components/ConsoleChart.vue'))

// 화면을 벗어나는 상세보기는 이벤트로 부모 콘솔에 알립니다. 콘솔이 해당 업무 화면을 엽니다.
const emit = defineEmits(['open-section'])
const props = defineProps({
  data: { type: Object, default: () => HUB_OVERVIEW },
  loading: Boolean,
  showEquipmentStatus: Boolean,
  equipmentQuery: { type: Object, default: null },
})
const number = new Intl.NumberFormat('ko-KR')
const equipmentIcons = { pump: Truck, spray: Target, supply: Settings, sensor: ScanLine }
// 종합현황은 최근 다섯 건을 미리 보여 주고 나머지 기록은 업무 화면에서 확인합니다.
const recentPreview = computed(() => props.data.recent.slice(0, 5))
const suspectsPreview = computed(() => props.data.suspects.slice(0, 5))
// 같은 처리 건수로 전체 차량 수, 도넛 비율, 이행률을 계산해 숫자와 차트가 어긋나지 않게 합니다.
const vehicleCount = computed(() =>
  props.data.processing.reduce((sum, item) => sum + item.count, 0),
)
const share = (count) => (vehicleCount.value ? (count / vehicleCount.value) * 100 : 0)
const compliance = computed(() =>
  share(props.data.processing.reduce((sum, item) => sum + (item.compliant ? item.count : 0), 0)),
)
const percent = (value) => value.toFixed(1) + '%'
const processingOption = computed(() => ({
  animation: false,
  series: [
    {
      type: 'pie',
      radius: ['75%', '100%'],
      label: { show: false },
      silent: true,
      data: vehicleCount.value
        ? props.data.processing.map(({ label, count, color }) => ({
            name: label,
            value: count,
            itemStyle: { color: `var(--hub-${color})` },
          }))
        : [{ value: 1, itemStyle: { color: 'var(--overview-line)' } }],
    },
  ],
}))

const stats = computed(() => [
  {
    label: '금일 출입 차량',
    value: props.loading ? '—' : number.format(vehicleCount.value),
    unit: '대',
    delta: props.data.changes.entries,
    icon: Truck,
  },
  {
    label: '금일 소독필증',
    value: props.loading ? '—' : number.format(props.data.certificates),
    unit: '건',
    delta: props.data.changes.certificates,
    icon: FileCheck2,
  },
  {
    label: '소독 이행률',
    value: props.loading ? '—' : percent(compliance.value),
    unit: '',
    delta: props.data.changes.compliance,
    icon: ShieldCheck,
  },
  {
    label: '미이행 의심',
    value: props.loading ? '—' : number.format(props.data.suspectCount ?? props.data.suspects.length),
    unit: '건',
    delta: props.data.changes.suspects,
    icon: TriangleAlert,
    alert: true,
  },
])

// 시간대별 건수에 맞춰 축 범위를 계산합니다. 가장 큰 막대 위에 수치가 들어갈 공간을 남깁니다.
const axisMax = computed(() =>
  Math.max(
    20,
    Math.ceil((Math.max(0, ...props.data.hourly.map((point) => point.count)) + 5) / 20) * 20,
  ),
)
// 시간대와 건수를 같은 순서로 넘겨 축, 막대, 라벨이 함께 바뀌게 합니다.
const hourlyOption = computed(() => ({
  animation: false,
  textStyle: { color: 'var(--auth-label)', fontSize: 11 },
  tooltip: { trigger: 'axis', confine: true, valueFormatter: (value) => number.format(value) + '대' },
  grid: { left: 30, right: 8, top: 20, bottom: 24 },
  xAxis: {
    type: 'category',
    data: props.data.hourly.map(({ hour }) => hour),
    axisLabel: { interval: 'auto', hideOverlap: true },
    axisTick: { show: false },
  },
  yAxis: {
    type: 'value',
    max: axisMax.value,
    interval: axisMax.value / 4,
    axisLabel: { fontSize: 10 },
    splitLine: { lineStyle: { color: 'var(--overview-line)' } },
  },
  series: [
    {
      type: 'bar',
      data: props.data.hourly.map(({ count }) => count),
      barCategoryGap: '8%',
      itemStyle: { color: 'var(--chart-1)', borderRadius: [4, 4, 0, 0] },
      labelLayout: { hideOverlap: true },
      label: {
        show: true, position: 'top', color: 'var(--auth-label)', fontWeight: 700,
        formatter: ({ value }) => value ? number.format(value) : '',
      },
    },
  ],
}))
</script>

<template>
  <div class="admin-overview hub-overview">
    <!-- 통합관리자와 같은 카드 클래스를 사용해 글꼴과 테마를 공유합니다. -->
    <div class="overview-kpis hub-overview__kpis" aria-label="거점소독시설 주요 집계">
      <article
        v-for="stat in stats"
        :key="stat.label"
        class="overview-card overview-kpi"
        :class="{ 'overview-kpi--alert': stat.alert }"
      >
        <h2><component :is="stat.icon" aria-hidden="true" />{{ stat.label }}</h2>
        <div class="overview-kpi__number">
          <strong>{{ stat.value }}</strong>{{ stat.unit }}
        </div>
        <span class="overview-kpi__icon" aria-hidden="true"><component :is="stat.icon" /></span>
        <p>{{ data === HUB_OVERVIEW ? '▲ 전일 대비 ' + stat.delta : stat.delta }}</p>
      </article>
    </div>

    <div class="hub-overview__grid">
      <section class="overview-card">
        <header class="overview-card__header">
          <h2><Target aria-hidden="true" />금일 차량 처리 현황</h2>
        </header>
        <div class="hub-processing">
          <div class="hub-processing__donut">
            <ConsoleChart class="hub-processing__chart" :option="processingOption" aria-hidden="true" />
            <div class="hub-processing__center">
              전체 차량<strong>{{ loading ? '—' : number.format(vehicleCount) }}<small>대</small></strong
              >이행률 {{ loading ? '—' : percent(compliance) }}
            </div>
          </div>
          <ul class="hub-processing__legend">
            <li
              v-for="item in data.processing"
              :key="item.label"
              :class="'hub-tone--' + item.color"
            >
              <span class="hub-processing__swatch" aria-hidden="true"></span
              ><span>{{ item.label }}</span>
              <strong>{{ loading ? '—' : number.format(item.count) }}대 ({{ loading ? '—' : percent(share(item.count)) }})</strong>
            </li>
          </ul>
        </div>
      </section>

      <section class="overview-card">
        <header class="overview-card__header">
          <h2><TrendingUp aria-hidden="true" />시간대별 차량 처리 추이</h2>
        </header>
        <ConsoleChart
          class="hub-hourly"
          :option="hourlyOption"
          :aria-label="data.hourly.map(({ hour, count }) => hour + ' ' + count + '대').join(', ')"
        />
      </section>

      <!-- 2차 개발 설정이 켜지면 부모 콘솔이 조회한 설비 상태를 이 카드에 표시합니다. -->
      <section v-if="showEquipmentStatus" class="overview-card">
        <header class="overview-card__header">
          <h2><Settings aria-hidden="true" />소독설비 운영 현황</h2>
          <button
            type="button"
            aria-label="소독설비 운영 현황 상세보기"
            @click="emit('open-section', '소독설비 모니터링')"
          >
            상세보기 <ChevronRight aria-hidden="true" />
          </button>
        </header>
        <ApiQueryStatus v-if="equipmentQuery" :pending="equipmentQuery.pending.value" :error="equipmentQuery.error.value" @retry="equipmentQuery.retry" />
        <div class="overview-table hub-table">
          <AppDataTable
            :data="data.equipment"
            aria-label="소독설비 운영 현황"
            empty-text="등록된 설비가 없습니다."
          >
            <ElTableColumn label="설비명" min-width="120">
              <template #default="{ row }">
                <component :is="equipmentIcons[row.icon]" aria-hidden="true" />{{ row.name }}
              </template>
            </ElTableColumn>
            <ElTableColumn label="운영 상태" width="90">
              <template #default="{ row }">
                <span
                  class="hub-pill hub-pill--solid"
                  :class="row.status === '정상' ? 'hub-tone--normal' : row.status === '고장' ? 'hub-tone--failed' : 'hub-tone--retry'"
                  >{{ row.status }}</span
                >
              </template>
            </ElTableColumn>
            <ElTableColumn prop="metric" label="주요 지표" min-width="135" />
          </AppDataTable>
        </div>
      </section>

      <section class="overview-card">
        <header class="overview-card__header">
          <h2><List aria-hidden="true" />최근 차량 소독 이력</h2>
          <button type="button" aria-label="차량 출입 이력 조회" @click="emit('open-section', '차량 출입 이력 조회')">
            출입 이력 <ChevronRight aria-hidden="true" />
          </button>
        </header>
        <div class="overview-table overview-table--compact hub-table">
          <AppDataTable :data="recentPreview" aria-label="최근 차량 소독 이력" empty-text="최근 소독 이력이 없습니다.">
            <!-- 번호 머리글과 상태 배지가 잘리지 않도록 필요한 열 너비를 확보합니다. -->
            <ElTableColumn label="번호" width="48" align="center">
              <template #default="{ $index }">{{ $index + 1 }}</template>
            </ElTableColumn>
            <!-- 시각이 두 줄로 접혀 이력 카드의 높이가 늘어나지 않도록 필요한 열 폭을 확보합니다. -->
            <ElTableColumn prop="time" label="출입 시각" min-width="105" class-name="overview-table__date" show-overflow-tooltip />
            <ElTableColumn prop="plate" label="차량번호" min-width="66" show-overflow-tooltip />
            <ElTableColumn prop="kind" label="차량 유형" min-width="66" show-overflow-tooltip />
            <ElTableColumn label="결과" width="80" align="center">
              <template #default="{ row }">
                <span class="hub-pill hub-tone--normal hub-pill--solid">{{ row.status }}</span>
              </template>
            </ElTableColumn>
            <ElTableColumn label="소독필증" min-width="82" align="center">
              <template #default="{ row }">
                <span class="hub-pill" :class="row.certificate === '미발급' ? 'hub-tone--failed' : 'hub-tone--normal'"
                  :title="row.certificateNo || undefined">{{ row.certificate }}</span>
              </template>
            </ElTableColumn>
          </AppDataTable>
        </div>
      </section>

      <section class="overview-card">
        <header class="overview-card__header">
          <h2><ShieldCheck aria-hidden="true" />최근 방역 미이행 의심 차량</h2>
          <button
            type="button"
            aria-label="최근 방역 미이행 의심 차량 상세보기"
            @click="emit('open-section', '방역 미이행 탐지')"
          >
            상세보기 <ChevronRight aria-hidden="true" />
          </button>
        </header>
        <div class="overview-table overview-table--compact hub-table">
          <AppDataTable
            :data="suspectsPreview"
            aria-label="최근 방역 미이행 의심 차량"
            empty-text="최근 방역 미이행 의심 차량이 없습니다."
          >
            <!-- 번호 머리글과 상태 배지가 잘리지 않도록 필요한 열 너비를 확보합니다. -->
            <ElTableColumn label="번호" width="48" align="center">
              <template #default="{ $index }">{{ $index + 1 }}</template>
            </ElTableColumn>
            <ElTableColumn prop="time" label="탐지 시각" min-width="105" class-name="overview-table__date" show-overflow-tooltip />
            <ElTableColumn prop="plate" label="차량번호" min-width="66" show-overflow-tooltip />
            <ElTableColumn prop="reason" label="탐지 사유" min-width="108" show-overflow-tooltip />
            <ElTableColumn label="상태" width="80" align="center">
              <template #default="{ row }">
                <span class="hub-pill" :class="'hub-tone--' + row.tone">{{ row.status }}</span>
              </template>
            </ElTableColumn>
          </AppDataTable>
        </div>
      </section>
    </div>
  </div>
</template>
