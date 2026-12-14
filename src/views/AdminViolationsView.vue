<!-- 관리자의 방역미이행탐지 화면 -->

<script setup>
import { computed, defineAsyncComponent, ref } from 'vue'
import { ChevronLeft, ChevronRight, ClipboardCheck, TriangleAlert, Truck } from 'lucide-vue-next'
import { ADMIN_VIOLATIONS, VIOLATION_STATES, VIOLATION_TYPES } from '../api/adminViolationDemo.js'

const DetectionBarChart = defineAsyncComponent(() => import('../components/ConsoleChart.vue'))

// 화면 시연 자료를 기본값으로 쓰되, 추후 같은 구조의 응답을 넘기면 집계와 목록을 함께 갱신합니다.
const props = defineProps({ items: { type: Array, default: () => ADMIN_VIOLATIONS } })
// 머리글과 본문 7행을 배치해 첨부 화면의 표 높이에서 행 간격이 과하게 늘어나지 않게 합니다.
const PAGE_SIZE = 7
const page = ref(1)
const selectedId = ref('')

// 요약과 차트는 목록을 세어 계산합니다. 별도 숫자를 적어 두지 않아 목록이 바뀌어도 집계가 어긋나지 않습니다.
const cards = computed(() => [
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
const types = computed(() =>
  Object.entries(VIOLATION_TYPES).map(([id, type]) => ({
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
const totalPages = computed(() => Math.max(1, Math.ceil(props.items.length / PAGE_SIZE)))
const currentPage = computed(() => Math.min(page.value, totalPages.value))
const rows = computed(() =>
  props.items.slice((currentPage.value - 1) * PAGE_SIZE, currentPage.value * PAGE_SIZE),
)
const selected = computed(
  () => rows.value.find((item) => item.id === selectedId.value) ?? rows.value[0],
)
const visiblePages = computed(() => {
  const first = Math.max(1, Math.min(currentPage.value - 1, totalPages.value - 2))
  return Array.from({ length: Math.min(3, totalPages.value) }, (_, index) => first + index)
})

function changePage(target) {
  page.value = target
  selectedId.value = ''
}
</script>

<template>
  <div class="vehicle-register vehicle-register--fill-results admin-violations">
    <p class="overview-intro">소독·출입·이동 기록을 연계하여 방역 미이행 의심 사례를 확인합니다.</p>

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
            <strong>{{ card.count }}</strong> 건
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
              <strong>{{ count }}건</strong>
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
        <!-- 목록에서 선택한 한 건의 차량과 연계 기록을 보여 줍니다. -->
        <dl v-if="selected" class="violation-detail">
          <div>
            <dt>대상 차량</dt>
            <dd>{{ selected.plate }}</dd>
          </div>
          <div>
            <dt>탐지 유형</dt>
            <dd>{{ VIOLATION_TYPES[selected.type].label }}</dd>
          </div>
          <div>
            <dt>출입 기록</dt>
            <dd>{{ selected.visit }}</dd>
          </div>
          <div>
            <dt>소독 기록</dt>
            <dd :class="{ 'violation-detail__missing': selected.record === '연계 기록 없음' }">
              {{ selected.record }}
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
          방역 미이행 탐지 목록 <span>전체 {{ items.length }}건</span>
        </h2>
      </header>
      <!-- 차량 등록 조회와 같은 높이 규칙을 쓰되 머리글과 현재 페이지의 최대 행 수를 기준으로 나눕니다. -->
      <div class="vehicle-register__table" :style="{ '--vehicle-result-rows': PAGE_SIZE + 1 }">
        <table aria-label="방역 미이행 탐지 목록">
          <thead>
            <tr>
              <th scope="col">차량번호</th>
              <th scope="col">탐지 사유</th>
              <th scope="col">발생 시각</th>
              <th scope="col">상태</th>
            </tr>
          </thead>
          <tbody>
            <!-- 행 클릭과 차량번호 버튼은 같은 항목을 선택합니다. 버튼에서는 클릭이 행으로 다시 전달되지 않게 합니다. -->
            <tr
              v-for="item in rows"
              :key="item.id"
              :class="{ 'violation-row--selected': selected?.id === item.id }"
              @click="selectedId = item.id"
            >
              <th scope="row">
                <button
                  class="vehicle-register__row-button"
                  type="button"
                  :aria-pressed="selected?.id === item.id"
                  @click.stop="selectedId = item.id"
                >
                  {{ item.plate }}
                </button>
              </th>
              <td>{{ VIOLATION_TYPES[item.type].label }}</td>
              <td>
                <time>{{ item.time }}</time>
              </td>
              <td>
                <span
                  class="facility-overview__badge"
                  :class="'facility-tone--' + VIOLATION_STATES[item.status].tone"
                  >{{ VIOLATION_STATES[item.status].label }}</span
                >
              </td>
            </tr>
            <tr v-if="!rows.length">
              <td colspan="4" class="vehicle-register__empty">탐지 내역이 없습니다.</td>
            </tr>
          </tbody>
        </table>
      </div>
      <nav
        v-if="totalPages > 1"
        class="vehicle-register__pagination"
        aria-label="방역 미이행 목록 페이지"
      >
        <button
          type="button"
          aria-label="이전 페이지"
          :disabled="currentPage === 1"
          @click="changePage(currentPage - 1)"
        >
          <ChevronLeft aria-hidden="true" />
        </button>
        <button
          v-for="value in visiblePages"
          :key="value"
          type="button"
          :aria-current="currentPage === value ? 'page' : undefined"
          @click="changePage(value)"
        >
          {{ value }}
        </button>
        <button
          type="button"
          aria-label="다음 페이지"
          :disabled="currentPage === totalPages"
          @click="changePage(currentPage + 1)"
        >
          <ChevronRight aria-hidden="true" />
        </button>
      </nav>
    </section>
  </div>
</template>
