<!-- 관리자 종합현황 화면 -->

<script setup>
import { computed, defineAsyncComponent, ref } from 'vue'
import {
  ChartNoAxesColumn,
  ChevronRight,
  ClipboardList,
  FileCheck2,
  List,
  MapPin,
  Satellite,
  ShieldCheck,
  TriangleAlert,
  Truck,
  Warehouse,
  WifiOff,
} from 'lucide-vue-next'

const ConsoleChart = defineAsyncComponent(() => import('../components/ConsoleChart.vue'))

// 종합현황의 상세보기는 콘솔에 메뉴 선택을 알려 기존 업무 화면으로 이동합니다.
const emit = defineEmits(['open-section'])

// 시안 재현용 데이터입니다. 전국 관리자 화면에서만 표시하며 서버나 GPS 장비에 연결하지 않습니다.
const indicators = [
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
const facilityStates = [
  { name: '정상 운영', count: 529, color: 'green' },
  { name: '점검 중', count: 12, color: 'yellow' },
  { name: '운영 중단', count: 9, color: 'red' },
]
const facilityTotal = facilityStates.reduce((total, { count }) => total + count, 0)
const visits = [
  ['14:28', '83가 9012', '거점소독시설', '홍성 거점소독시설', '완료'],
  ['14:10', '12가 3456', '거점소독시설', '보령 거점소독시설', '완료'],
  ['13:47', '91나 5678', '통제초소', '예산 통제초소', '확인중'],
  ['13:26', '45버 7789', '거점소독시설', '청양 거점소독시설', '완료'],
  ['13:02', '77거 2468', '통제초소', '공주 통제초소', '완료'],
]

// 지도 좌표는 판넬 안의 SVG 좌표입니다. 지도의 확대는 이 좌표 전체에 같은 비율로 적용합니다.
const points = [
  [91, 46, 0],
  [113, 56, 1],
  [132, 41, 0],
  [152, 56, 0],
  [100, 78, 0],
  [121, 89, 1],
  [147, 80, 1],
  [169, 79, 0],
  [85, 99, 1],
  [104, 119, 1],
  [133, 113, 0],
  [159, 110, 1],
  [186, 104, 0],
  [77, 125, 0],
  [93, 151, 0],
  [122, 147, 0],
  [154, 142, 1],
  [177, 154, 0],
  [102, 175, 0],
  [139, 174, 1],
  [161, 174, 0],
  [78, 191, 1],
  [113, 204, 0],
  [144, 196, 0],
]
const zoom = ref(1)
function changeZoom(amount) {
  zoom.value = Math.min(2, Math.max(1, Number((zoom.value + amount).toFixed(1))))
}

// 통계 지표와 기간을 바꾸면 막대에 표시할 값과 축의 단위가 함께 바뀝니다.
const metrics = [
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
const metricIndex = ref(0)
const period = ref(7)
const metric = computed(() => metrics[metricIndex.value])
const bars = computed(() =>
  metric.value.values
    .map((value, index) => ({
      value,
      label: '12/' + String(index + 4).padStart(2, '0'),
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
    grid: { left: 40, right: 0, top: 9, bottom: 23 },
    xAxis: {
      type: 'category',
      data: bars.value.map(({ label }) => label),
      axisTick: { show: false },
      axisLabel: { interval: 0, fontSize: 11 },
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
      label: {
        show: true,
        position: 'top',
        color: chartText.color,
        fontWeight: 700,
        formatter: ({ value }) => formatValue(value),
      },
    }],
  }
})

// 도넛의 색과 범례에 같은 팔레트와 집계 건수를 사용합니다.
const facilityOption = {
  animation: false,
  series: [{
    type: 'pie',
    radius: ['73%', '100%'],
    label: { show: false },
    silent: true,
    data: facilityStates.map(({ name, count, color }) => ({
      name,
      value: count,
      itemStyle: { color: 'var(--overview-' + color + ')' },
    })),
  }],
}

const complianceOption = {
  animation: false,
  grid: { left: 0, right: 0, top: 0, bottom: 0, outerBoundsMode: 'none' },
  xAxis: { type: 'value', show: false, max: 100 },
  yAxis: { type: 'category', show: false, data: ['방역 이행률'] },
  series: [
    { type: 'bar', stack: 'rate', data: [98.7], itemStyle: { color: 'var(--status-normal)' }, silent: true },
    { type: 'bar', stack: 'rate', data: [1.3], itemStyle: { color: 'var(--status-unknown)' }, silent: true },
  ].map((series) => ({ ...series, barWidth: '100%' })),
}

// 이전 시연 SVG의 추이를 시각 좌표에서 건수로 환산해 같은 흐름을 유지합니다.
const gpsTrend = [[6, 9318], [7.3, 12045], [8.6, 13409], [9.9, 14545], [11.3, 14545], [12.6, 16591], [14, 18421]]
const gpsOption = {
  animation: false,
  textStyle: { ...chartText, fontSize: 14 },
  grid: { left: 63, right: 25, top: 24, bottom: 32 },
  xAxis: {
    type: 'value',
    min: 6,
    max: 14,
    interval: 2,
    axisTick: { show: false },
    axisLabel: {
      formatter: (value) => String(value).padStart(2, '0') + '시',
    },
    splitLine: { show: false },
  },
  yAxis: {
    type: 'value',
    max: 25000,
    interval: 5000,
    splitLine: valueGrid,
    axisLabel: { formatter: (value) => value === 0 || value % 10000 === 5000 ? formatNumber(value) : '' },
  },
  series: [{
    type: 'line',
    symbol: 'emptyCircle',
    symbolSize: 8,
    lineStyle: { color: 'var(--chart-4)' },
    itemStyle: { color: 'var(--chart-4)' },
    areaStyle: { color: 'var(--info-bg)', opacity: 1 },
    data: gpsTrend.map((value, index) => ({
      value,
      symbol: index === 5 ? 'none' : 'emptyCircle',
      label: {
        show: index === gpsTrend.length - 1,
        position: 'top',
        color: 'var(--overview-green)',
        fontWeight: 800,
        formatter: () => formatNumber(value[1]),
      },
    })),
  }],
}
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
            <div class="overview-donut" :aria-label="'전체 시설 ' + facilityTotal + '개소'">
              <ConsoleChart class="overview-donut__chart" :option="facilityOption" aria-hidden="true" />
              <div class="overview-donut__center"><span>전체</span><br /><strong>{{ facilityTotal }}</strong> 개소</div>
            </div>
            <ul class="overview-legend">
              <li v-for="state in facilityStates" :key="state.name">
                <span class="overview-dot" :class="'overview-dot--' + state.color"></span>
                <span>{{ state.name }}</span>
                <strong>{{ state.count }}개소 ({{ ((state.count / facilityTotal) * 100).toFixed(1) }}%)</strong>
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
              <span>▸ 방역 이행 98.7%</span><span>미이행 1.3%</span>
            </div>
            <dl class="overview-split">
              <div>
                <dt>이행 차량</dt>
                <dd>85,111 <small>대</small></dd>
              </div>
              <div>
                <dt>미이행 차량</dt>
                <dd>1,136 <small>대</small></dd>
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
          <!-- 실제 지리 데이터 대신 시연용 지도와 시설 위치를 같은 좌표계에 표시합니다. -->
          <div class="overview-map__drawing">
            <svg viewBox="50 22 168 217" role="img" aria-label="시연용 대한민국 방역시설 분포도">
              <g :transform="`translate(133 120) scale(${zoom}) translate(-133 -120)`">
                <path
                  class="overview-map__land"
                  d="M150 24l10 9 11 17 13 14 8 19 8 17-2 14 5 17-3 17-9 12-10 6 1 12-10 8-14-1-8 10-14-2-8 9-10-1-5 14-13-4-7 4-5-8-13 6-8-9 5-10-9-8-5-14 4-10-6-10 8-10-3-10 11-12-4-9 7-8-5-9 10-4 3-10 16-3 5-8 17 2 7-7 13 2z M144 222l8-6 16 1 5 7-10 6-15-2z"
                />
                <path
                  class="overview-map__boundary"
                  d="M88 68l25 19 18-19 30-3m-47 22-4 27 18 12 24-10 34-7m-76 5-29 12m47 0 2 28-22 16-30-8m52-8 26-13 40 8m-66 5 14 27 30 3m-66-14 2 23-17 13"
                />
                <g
                  v-for="([x, y, kind], index) in points"
                  :key="index"
                  :transform="`translate(${x} ${y})`"
                  :class="kind ? 'overview-map__pin--blue' : 'overview-map__pin--green'"
                >
                  <path d="M0 5C-1 3-5 0-5-3a5 5 0 1 1 10 0c0 3-4 6-5 8z" />
                  <circle cy="-3" r="1.8" fill="white" />
                </g>
              </g>
            </svg>
            <div class="overview-map__zoom">
              <button
                type="button"
                aria-label="지도 확대"
                :disabled="zoom >= 2"
                @click="changeZoom(0.2)"
              >
                +
              </button>
              <button
                type="button"
                aria-label="지도 축소"
                :disabled="zoom <= 1"
                @click="changeZoom(-0.2)"
              >
                −
              </button>
            </div>
          </div>
          <dl class="overview-map__count">
            <div>
              <dt><MapPin class="overview-map__pin--green" />거점소독시설</dt>
              <dd>128 <small>개소</small></dd>
            </div>
            <div>
              <dt><MapPin class="overview-map__pin--blue" />통제초소</dt>
              <dd>412 <small>개소</small></dd>
            </div>
            <div>
              <dt>전체</dt>
              <dd>550 <small>개소</small></dd>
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
            <dd>84,632 <small>대 (98.1%)</small></dd>
          </div>
          <div>
            <dt><WifiOff aria-hidden="true" /> GPS 미수신 차량</dt>
            <dd>1,615 <small>대 (1.9%)</small></dd>
          </div>
        </dl>
        <div class="overview-gps__chart">
          <h3>실시간 이동 차량 추이</h3>
          <ConsoleChart
            class="overview-gps__trend"
            :option="gpsOption"
            aria-label="06시부터 14시까지 이동 차량이 증가해 18,421대에 도달"
          />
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
        <div class="overview-table">
          <table aria-label="최근 차량 출입 이력">
            <thead>
              <tr>
                <th scope="col">발생시각</th>
                <th scope="col">차량번호</th>
                <th scope="col">시설구분</th>
                <th scope="col">시설명</th>
                <th scope="col">소독 여부</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="[time, plate, facility, name, status] in visits" :key="plate">
                <td>2026.12.10 {{ time }}</td>
                <td>{{ plate }}</td>
                <td>{{ facility }}</td>
                <td>{{ name }}</td>
                <td>
                  <span
                    class="overview-status"
                    :class="{ 'overview-status--pending': status !== '완료' }"
                    >{{ status }}</span
                  >
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </div>
  </div>
</template>
