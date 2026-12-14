<!-- 관리자의 소독필증조회 화면 -->

<script setup>
import { computed, ref, watch } from 'vue'
import {
  ChevronLeft,
  ChevronRight,
  CircleCheck,
  Search,
  TriangleAlert,
  Truck,
} from 'lucide-vue-next'
import { ADMIN_CERTIFICATE_TOTALS, ADMIN_CERTIFICATES } from '../api/adminCertificateDemo.js'
import { DISTRICTS_BY_PROVINCE } from '../constants/koreanDistricts.js'

const PAGE_SIZE = 10
// 기본 조회 기간에 이틀치 예시를 포함해 페이지 이동을 확인할 수 있게 합니다.
const start = ref('2026-12-09')
const end = ref('2026-12-10')
const province = ref('')
const district = ref('')
const query = ref('')
const page = ref(1)
const provinces = Object.keys(DISTRICTS_BY_PROVINCE)
const districts = computed(() => DISTRICTS_BY_PROVINCE[province.value]?.split(' ') ?? [])
const numberFormat = new Intl.NumberFormat('ko-KR')

// 상단 집계는 시안 값입니다. 유효율은 유효 필증 수를 전체 발급 수로 나누어 계산합니다.
const { issued, valid, expired } = ADMIN_CERTIFICATE_TOTALS
const stats = [
  { label: '금일 발급', count: issued, icon: Truck, tone: 'normal' },
  {
    label: '유효 필증',
    count: valid,
    icon: CircleCheck,
    tone: 'normal',
    rate: issued ? ((valid / issued) * 100).toFixed(1) + '%' : '0.0%',
  },
  { label: '만료 필증', count: expired, icon: TriangleAlert, tone: 'stopped' },
]

// 번호에 있는 공백과 하이픈을 빼서 예시처럼 붙여 입력해도 찾을 수 있게 합니다.
const normalize = (value) => value.replace(/[\s-]/g, '')
const invalidRange = computed(() => Boolean(start.value && end.value && start.value > end.value))
const matches = computed(() => {
  if (invalidRange.value) return []
  const searchText = normalize(query.value)
  return ADMIN_CERTIFICATES.filter(
    (item) =>
      (!start.value || item.date >= start.value) &&
      (!end.value || item.date <= end.value) &&
      (!province.value || item.province === province.value) &&
      (!district.value || item.district === district.value) &&
      (!searchText ||
        normalize(item.plate).includes(searchText) ||
        normalize(item.number).includes(searchText)),
  ).sort((left, right) => (right.date + right.time).localeCompare(left.date + left.time))
})
const totalPages = computed(() => Math.max(1, Math.ceil(matches.value.length / PAGE_SIZE)))
const pageRows = computed(() =>
  matches.value.slice((page.value - 1) * PAGE_SIZE, page.value * PAGE_SIZE),
)

// 조건을 바꿀 때 이전 페이지 번호 때문에 새 결과가 보이지 않는 상황을 막습니다.
watch([start, end, province, district, query], () => {
  page.value = 1
})

function displayIssuedAt(item) {
  return start.value && start.value === end.value
    ? item.time
    : item.date.replaceAll('-', '.') + ' ' + item.time
}
</script>

<template>
  <div class="vehicle-register admin-certificates">
    <p class="overview-intro">축산관계차량의 소독필증 발급 이력 및 유효 상태를 확인합니다.</p>

    <!-- 기존 조회 화면의 카드 모양과 운영 상태 색을 재사용합니다. -->
    <div
      class="vehicle-register__summary admin-certificates__summary facility-overview__summary"
      aria-label="소독필증 집계"
    >
      <article
        v-for="stat in stats"
        :key="stat.label"
        class="vehicle-register__card facility-overview__stat"
        :class="'facility-tone--' + stat.tone"
      >
        <div>
          <h2>{{ stat.label }}</h2>
          <p>
            <strong>{{ numberFormat.format(stat.count) }}</strong> 건
          </p>
        </div>
        <div class="facility-overview__symbol">
          <span class="vehicle-register__mark"
            ><component :is="stat.icon" aria-hidden="true"
          /></span>
          <small v-if="stat.rate">({{ stat.rate }})</small>
        </div>
      </article>
    </div>

    <!-- 시안처럼 별도의 조회 버튼 없이 필터를 바꾸면 결과 목록에 바로 적용됩니다. -->
    <form
      class="vehicle-register__card vehicle-register__filters admin-certificates__filters"
      @submit.prevent
    >
      <div class="admin-certificates__dates" role="group" aria-label="발급 기간">
        <strong>발급 기간</strong>
        <input v-model="start" type="date" aria-label="발급 시작일" />
        <span aria-hidden="true">~</span>
        <input v-model="end" type="date" aria-label="발급 종료일" />
      </div>
      <!-- 시·도를 바꾸면 이전 지역의 시·군·구 선택을 초기화합니다. -->
      <div class="admin-certificates__facility" role="group" aria-label="발급 시설 지역">
        <select v-model="province" aria-label="발급 시설 시·도" @change="district = ''">
          <option value="">전체 시·도</option>
          <option v-for="name in provinces" :key="name">{{ name }}</option>
        </select>
        <select v-model="district" aria-label="발급 시설 시·군·구" :disabled="!districts.length">
          <option value="">전체 시·군·구</option>
          <option v-for="name in districts" :key="name">{{ name }}</option>
        </select>
      </div>
      <label class="vehicle-register__plate-search">
        <Search aria-hidden="true" />
        <input
          v-model.trim="query"
          type="search"
          aria-label="차량번호 또는 필증번호 검색"
          placeholder="차량번호 / 필증번호 검색"
        />
      </label>
      <p v-if="invalidRange" class="vehicle-register__notice" role="alert">
        발급 시작일은 종료일보다 늦을 수 없습니다.
      </p>
    </form>

    <section
      class="vehicle-register__card vehicle-register__results"
      aria-labelledby="admin-certificates-title"
    >
      <header class="vehicle-register__results-header">
        <h2 id="admin-certificates-title">
          소독필증 목록
          <span aria-live="polite">(전체 {{ numberFormat.format(matches.length) }}건)</span>
        </h2>
      </header>
      <div
        class="vehicle-register__table admin-certificates__table"
        :style="{ '--certificate-table-rows': PAGE_SIZE + 1 }"
      >
        <table aria-label="관리자 소독필증 목록">
          <thead>
            <tr>
              <th scope="col">번호</th>
              <th scope="col">발급 일시</th>
              <th scope="col">차량번호</th>
              <th scope="col">필증번호</th>
              <th scope="col">발급 시설</th>
              <th scope="col">상태</th>
            </tr>
          </thead>
          <tbody>
            <!-- 목록 번호는 페이지를 넘겨도 이어지고, 각 필증의 상태는 색과 글자로 함께 표시합니다. -->
            <tr v-for="(item, index) in pageRows" :key="item.number">
              <td>{{ (page - 1) * PAGE_SIZE + index + 1 }}</td>
              <td>
                <time :datetime="item.date + 'T' + item.time + '+09:00'">{{
                  displayIssuedAt(item)
                }}</time>
              </td>
              <td>{{ item.plate }}</td>
              <th scope="row">{{ item.number }}</th>
              <td>{{ item.facility }}</td>
              <td>
                <span
                  class="vehicle-register__badge"
                  :class="{ 'vehicle-register__badge--danger': !item.valid }"
                  >{{ item.valid ? '유효' : '만료' }}</span
                >
              </td>
            </tr>
            <tr v-if="!pageRows.length">
              <td colspan="6" class="vehicle-register__empty">
                조회 조건에 맞는 소독필증이 없습니다.
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <nav class="vehicle-register__pagination" aria-label="소독필증 목록 페이지">
        <button type="button" aria-label="이전 페이지" :disabled="page === 1" @click="page--">
          <ChevronLeft aria-hidden="true" />
        </button>
        <button
          v-for="value in totalPages"
          :key="value"
          type="button"
          :aria-current="page === value ? 'page' : undefined"
          @click="page = value"
        >
          {{ value }}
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
