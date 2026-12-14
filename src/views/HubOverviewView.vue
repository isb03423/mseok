<!-- 거점소독시설 관리자 종합현황 화면 -->

<script setup>
import { computed, defineAsyncComponent } from 'vue'
import {
  ChevronRight,
  CircleAlert,
  CircleCheck,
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
import { HUB_OVERVIEW } from '../api/hubOverviewDemo.js'

const ConsoleChart = defineAsyncComponent(() => import('../components/ConsoleChart.vue'))

// 화면을 벗어나는 상세보기는 이벤트로 부모 콘솔에 알립니다. 부모가 기존 사이드바 메뉴를 엽니다.
const emit = defineEmits(['open-section'])
const props = defineProps({ data: { type: Object, default: () => HUB_OVERVIEW } })
const number = new Intl.NumberFormat('ko-KR')
const equipmentIcons = { pump: Truck, spray: Target, supply: Settings, sensor: ScanLine }
const maintenanceIcons = { normal: CircleCheck, retry: TriangleAlert, failed: CircleAlert }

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
    value: number.format(vehicleCount.value),
    unit: '대',
    delta: props.data.changes.entries,
    icon: Truck,
  },
  {
    label: '금일 소독필증',
    value: number.format(props.data.certificates),
    unit: '건',
    delta: props.data.changes.certificates,
    icon: FileCheck2,
  },
  {
    label: '소독 이행률',
    value: percent(compliance.value),
    unit: '',
    delta: props.data.changes.compliance,
    icon: ShieldCheck,
  },
  {
    label: '미이행 의심',
    value: number.format(props.data.suspects.length),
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
  grid: { left: 22, right: 0, top: 6, bottom: 20 },
  xAxis: {
    type: 'category',
    data: props.data.hourly.map(({ hour }) => hour),
    axisLabel: { interval: 0 },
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
      label: { show: true, position: 'top', color: 'var(--auth-label)', fontWeight: 700 },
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
        <p>▲ 전일 대비 {{ stat.delta }}</p>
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
              전체 차량<strong>{{ number.format(vehicleCount) }}<small>대</small></strong
              >이행률 {{ percent(compliance) }}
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
              <strong>{{ number.format(item.count) }}대 ({{ percent(share(item.count)) }})</strong>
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

      <section class="overview-card">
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
        <div class="overview-table hub-table">
          <table aria-label="소독설비 운영 현황">
            <thead>
              <tr>
                <th scope="col">설비명</th>
                <th scope="col">운영 상태</th>
                <th scope="col">주요 지표</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="item in data.equipment" :key="item.name">
                <th scope="row">
                  <component :is="equipmentIcons[item.icon]" aria-hidden="true" />{{ item.name }}
                </th>
                <td>
                  <span class="hub-pill hub-tone--normal hub-pill--solid">{{ item.status }}</span>
                </td>
                <td>{{ item.metric }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <section class="overview-card">
        <header class="overview-card__header">
          <h2><TrendingUp aria-hidden="true" />소독설비 예지보전 현황</h2>
          <button
            type="button"
            aria-label="소독설비 예지보전 현황 상세보기"
            @click="emit('open-section', '소독설비 예지보전')"
          >
            상세보기 <ChevronRight aria-hidden="true" />
          </button>
        </header>
        <div class="hub-maintenance">
          <dl class="hub-maintenance__totals">
            <div
              v-for="item in data.maintenance.counts"
              :key="item.label"
              :class="'hub-tone--' + item.tone"
            >
              <component :is="maintenanceIcons[item.tone]" aria-hidden="true" />
              <dt>{{ item.label }}</dt>
              <dd>
                <strong>{{ item.count }}</strong>건
              </dd>
            </div>
          </dl>
          <div v-if="data.maintenance.warning" class="hub-maintenance__warning hub-tone--retry">
            <TriangleAlert aria-hidden="true" />
            <div>
              <strong>{{ data.maintenance.warning.title }}</strong>
              <p>예측 고장 시점 · {{ data.maintenance.warning.date }}</p>
              <p>권장 조치 · {{ data.maintenance.warning.action }}</p>
            </div>
          </div>
        </div>
      </section>

      <section class="overview-card">
        <header class="overview-card__header">
          <h2><List aria-hidden="true" />최근 차량 소독 이력</h2>
        </header>
        <!-- 열 제목과 행 제목을 표에 연결해 스크린 리더도 차량번호와 각 값을 함께 읽도록 합니다. -->
        <div class="overview-table hub-table">
          <table aria-label="최근 차량 소독 이력">
            <thead>
              <tr>
                <th scope="col">번호</th>
                <th scope="col">입차 시각</th>
                <th scope="col">차량번호</th>
                <th scope="col">차량 유형</th>
                <th scope="col">소독 결과</th>
                <th scope="col">소독필증</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="(item, index) in data.recent" :key="item.plate">
                <td>{{ index + 1 }}</td>
                <td>{{ item.time }}</td>
                <th scope="row">{{ item.plate }}</th>
                <td>{{ item.kind }}</td>
                <td>
                  <span class="hub-pill hub-tone--normal hub-pill--solid">{{ item.status }}</span>
                </td>
                <td>
                  <span class="hub-pill hub-tone--normal">{{ item.certificate }}</span>
                </td>
              </tr>
            </tbody>
          </table>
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
        <div class="overview-table hub-table">
          <table aria-label="최근 방역 미이행 의심 차량">
            <thead>
              <tr>
                <th scope="col">번호</th>
                <th scope="col">탐지 시각</th>
                <th scope="col">차량번호</th>
                <th scope="col">탐지 사유</th>
                <th scope="col">상태</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="(item, index) in data.suspects" :key="item.plate">
                <td>{{ index + 1 }}</td>
                <td>{{ item.time }}</td>
                <th scope="row">{{ item.plate }}</th>
                <td class="hub-table__reason">{{ item.reason }}</td>
                <td>
                  <span class="hub-pill" :class="'hub-tone--' + item.tone">{{
                    item.status
                  }}</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </div>
  </div>
</template>
