<!-- 관리자/거점소독시설 관리자의 차량 출입 이력조회 화면 -->

<script setup>
import { computed, reactive, ref } from 'vue'
import {
  ChevronLeft,
  ChevronRight,
  ChevronsUpDown,
  CircleCheck,
  FileCheck2,
  Layers,
  List,
  TriangleAlert,
  Truck,
} from 'lucide-vue-next'
import { ADMIN_VEHICLE_VISITS, ADMIN_VISIT_SUMMARY } from '../api/adminVehicleVisitDemo.js'
import { DISTRICTS_BY_PROVINCE } from '../constants/koreanDistricts.js'

// 두 역할이 검색과 목록을 공유하고, 통합 관리자에게만 전국 집계 카드를 표시합니다.
defineProps({ showSummary: { type: Boolean, default: true } })

const PAGE_SIZE = 10
const icons = { truck: Truck, check: FileCheck2, alert: TriangleAlert, total: Layers }
const defaults = {
  from: '2026-12-01T00:00',
  to: '2026-12-10T23:59',
  facilityType: '',
  region: '',
  facility: '',
  plate: '',
  direction: '',
  status: '',
}
const regions = Object.keys(DISTRICTS_BY_PROVINCE)
const facilityTypes = ['거점소독시설', '통제초소']
const directions = ['입차', '출차', '통과']

// draft에는 입력 중인 값, filters에는 마지막으로 조회 버튼을 눌렀을 때의 조건을 보관합니다.
const draft = reactive({ ...defaults })
const filters = ref({ ...defaults })
const page = ref(1)
const newestFirst = ref(true)
const error = ref('')

const normalizePlate = (value) => value.replace(/\s/g, '')
const formatTime = (value) => value.replaceAll('-', '.').replace('T', ' ')

// 입력한 종료 시각의 분 전체를 포함하기 위해 초를 자르고 비교합니다.
const results = computed(() => {
  const { from, to, facilityType, region, facility, plate, direction, status } = filters.value
  return ADMIN_VEHICLE_VISITS.filter((visit) => {
    const minute = visit.time.slice(0, 16)
    return (
      (!from || minute >= from) &&
      (!to || minute <= to) &&
      (!facilityType || visit.facilityType === facilityType) &&
      (!region || visit.region === region) &&
      (!facility || visit.facility.includes(facility)) &&
      (!plate || normalizePlate(visit.plate).includes(normalizePlate(plate))) &&
      (!direction || visit.direction === direction) &&
      (!status || visit.confirmed === (status === 'confirmed'))
    )
  }).sort((left, right) =>
    newestFirst.value ? right.time.localeCompare(left.time) : left.time.localeCompare(right.time),
  )
})

const totalPages = computed(() => Math.max(1, Math.ceil(results.value.length / PAGE_SIZE)))
const pageRows = computed(() =>
  results.value.slice((page.value - 1) * PAGE_SIZE, page.value * PAGE_SIZE),
)

function search() {
  if (draft.from && draft.to && draft.from > draft.to) {
    error.value = '조회 시작은 종료보다 늦을 수 없습니다.'
    return
  }
  error.value = ''
  filters.value = { ...draft }
  page.value = 1
}

// 초기화는 입력값과 조회 결과를 동시에 최초 상태로 되돌립니다.
function reset() {
  Object.assign(draft, defaults)
  newestFirst.value = true
  search()
}

function toggleSort() {
  newestFirst.value = !newestFirst.value
  page.value = 1
}
</script>

<template>
  <div class="vehicle-register vehicle-register--fill-results vehicle-visits">
    <p class="overview-intro">축산관계차량의 시설별 출입 기록 및 소독 이력을 확인합니다.</p>

    <!-- 상단은 시안의 전체 집계 예시이며, 목록 위의 건수는 현재 검색된 시연 기록 수입니다. -->
    <div v-if="showSummary" class="vehicle-register__summary" aria-label="차량 출입 현황">
      <article
        v-for="card in ADMIN_VISIT_SUMMARY"
        :key="card.label"
        class="vehicle-register__card"
        :class="{ 'vehicle-register__summary--alert': card.icon === 'alert' }"
      >
        <span class="vehicle-register__mark"
          ><component :is="icons[card.icon]" aria-hidden="true"
        /></span>
        <div>
          <h2>{{ card.label }}</h2>
          <p>
            <strong>{{ card.count }}</strong> 건
          </p>
          <p v-if="card.change" class="vehicle-visits__change">▲ {{ card.change }}</p>
        </div>
      </article>
    </div>

    <!-- 기본 입력과 선택 상자를 사용해 키보드에서도 검색 조건을 설정할 수 있습니다. -->
    <form
      class="vehicle-register__card vehicle-register__filters vehicle-visits__filters"
      @submit.prevent="search"
    >
      <div class="vehicle-visits__range" role="group" aria-label="조회 기간">
        <span>조회 기간</span>
        <input v-model="draft.from" type="datetime-local" aria-label="조회 시작 일시" />
        <span aria-hidden="true">~</span>
        <input v-model="draft.to" type="datetime-local" aria-label="조회 종료 일시" />
      </div>
      <label
        >시설 유형
        <select v-model="draft.facilityType">
          <option value="">전체</option>
          <option v-for="type in facilityTypes" :key="type">{{ type }}</option>
        </select>
      </label>
      <label
        >지역
        <select v-model="draft.region">
          <option value="">전체 지역</option>
          <option v-for="region in regions" :key="region">{{ region }}</option>
        </select>
      </label>
      <label
        >시설명
        <input v-model.trim="draft.facility" type="search" placeholder="시설명을 입력하세요." />
      </label>
      <label
        >차량번호
        <input
          v-model.trim="draft.plate"
          type="search"
          placeholder="차량번호를 입력하세요. (예: 83다9012)"
        />
      </label>
      <label
        >출입 구분
        <select v-model="draft.direction">
          <option value="">전체</option>
          <option v-for="direction in directions" :key="direction">{{ direction }}</option>
        </select>
      </label>
      <label
        >소독 상태
        <select v-model="draft.status">
          <option value="">전체</option>
          <option value="confirmed">확인</option>
          <option value="unconfirmed">미확인</option>
        </select>
      </label>
      <div class="vehicle-visits__actions">
        <button class="vehicle-register__submit" type="submit">
          조회
        </button>
        <button class="vehicle-visits__reset" type="button" @click="reset">
          초기화
        </button>
      </div>
      <p v-if="error" class="vehicle-register__notice" role="alert">{{ error }}</p>
    </form>

    <section
      class="vehicle-register__card vehicle-register__results"
      aria-labelledby="vehicle-visits-title"
    >
      <header class="vehicle-register__results-header">
        <h2 id="vehicle-visits-title">
          <List aria-hidden="true" /> 출입 이력 목록
          <span aria-live="polite">총 {{ results.length.toLocaleString('ko-KR') }}건</span>
        </h2>
      </header>
      <!-- 페이지당 최대 행 수를 공통 표 스타일에 넘겨 1·2페이지 행 높이를 맞춥니다. -->
      <div
        class="vehicle-register__table vehicle-visits__table"
        :style="{ '--vehicle-result-rows': PAGE_SIZE + 1 }"
      >
        <table aria-label="차량 출입 이력 목록">
          <thead>
            <tr>
              <th scope="col">번호</th>
              <!-- aria-sort는 표를 읽는 보조기기에 현재 시간 정렬 방향을 전달합니다. -->
              <th scope="col" :aria-sort="newestFirst ? 'descending' : 'ascending'">
                <button class="vehicle-visits__sort" type="button" @click="toggleSort">
                  출입 일시 <ChevronsUpDown aria-hidden="true" />
                </button>
              </th>
              <th scope="col">차량번호</th>
              <th scope="col">차종</th>
              <th scope="col">시설명</th>
              <th scope="col">시설 유형</th>
              <th scope="col">출입 구분</th>
              <th scope="col">소독 상태</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(visit, index) in pageRows" :key="visit.id">
              <td>{{ (page - 1) * PAGE_SIZE + index + 1 }}</td>
              <td>{{ formatTime(visit.time) }}</td>
              <th scope="row">{{ visit.plate }}</th>
              <td>{{ visit.vehicleType }}</td>
              <td>{{ visit.facility }}</td>
              <td>
                <span
                  class="vehicle-register__badge"
                  :class="{ 'vehicle-visits__badge--blue': visit.facilityType === '통제초소' }"
                  >{{ visit.facilityType }}</span
                >
              </td>
              <td>
                <span
                  class="vehicle-register__badge"
                  :class="{
                    'vehicle-visits__badge--blue': visit.direction === '출차',
                    'vehicle-visits__badge--purple': visit.direction === '통과',
                  }"
                  >{{ visit.direction }}</span
                >
              </td>
              <td>
                <span
                  class="vehicle-register__badge vehicle-visits__status"
                  :class="{ 'vehicle-register__badge--danger': !visit.confirmed }"
                >
                  <component
                    :is="visit.confirmed ? CircleCheck : TriangleAlert"
                    aria-hidden="true"
                  />
                  {{ visit.confirmed ? '확인' : '미확인' }}
                </span>
              </td>
            </tr>
            <tr v-if="!pageRows.length">
              <td colspan="8" class="vehicle-register__empty">
                조회 조건에 맞는 출입 이력이 없습니다.
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <nav v-if="totalPages > 1" class="vehicle-register__pagination" aria-label="출입 이력 페이지">
        <button type="button" aria-label="이전 페이지" :disabled="page === 1" @click="page--">
          <ChevronLeft aria-hidden="true" />
        </button>
        <button
          v-for="number in totalPages"
          :key="number"
          type="button"
          :aria-current="page === number ? 'page' : undefined"
          @click="page = number"
        >
          {{ number }}
        </button>
        <button
          type="button"
          aria-label="다음 페이지"
          :disabled="page === totalPages"
          @click="page++"
        >
          <ChevronRight aria-hidden="true" />
        </button>
      </nav>
    </section>
  </div>
</template>
