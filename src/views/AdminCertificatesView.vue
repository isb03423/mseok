<!-- 관리자의 소독필증조회 화면 -->

<script setup>
import { computed, ref, watch } from 'vue'
import {
  CircleCheck,
  Search,
  TriangleAlert,
  Truck,
} from 'lucide-vue-next'
import { ElTableColumn } from 'element-plus'
import { ADMIN_CERTIFICATE_TOTALS, ADMIN_CERTIFICATES } from '../api/adminCertificateDemo.js'
import { DISTRICTS_BY_PROVINCE, regionSearchNames } from '../constants/koreanDistricts.js'
import { isDemoMode } from '../api/client.js'
import { datePart, loadCertificates, timePart } from '../api/operations.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import { useDebouncedSearch } from '../composables/useDebouncedSearch.js'
import ApiQueryStatus from '../components/ApiQueryStatus.vue'
import AppDataTable from '../components/AppDataTable.vue'
import AppPagination from '../components/AppPagination.vue'
import InlineFeedback from '../components/InlineFeedback.vue';

const demoMode = isDemoMode()
const PAGE_SIZE = 10
// 기본 조회 기간에 이틀치 예시를 포함해 페이지 이동을 확인할 수 있게 합니다.
const start = ref(demoMode ? '2026-12-09' : '')
const end = ref(demoMode ? '2026-12-10' : '')
const province = ref('')
const district = ref('')
const query = ref('')
const page = ref(1)
const provinces = Object.keys(DISTRICTS_BY_PROVINCE)
const districts = computed(() => DISTRICTS_BY_PROVINCE[province.value]?.split(' ') ?? [])
const numberFormat = new Intl.NumberFormat('ko-KR')
const keyword = useDebouncedSearch(query)

// 상단 집계는 시안 값입니다. 유효율은 유효 필증 수를 전체 발급 수로 나누어 계산합니다.
const stats = computed(() => {
  const data = listing.data.value?.summary
  // 로딩 중에도 상단 소독필증 집계 카드 3개를 유지해 화면이 흔들리지 않게 합니다.
  if (!demoMode && !data) {
    return [
      { label: '금일 발급', count: null, icon: Truck, tone: 'normal' },
      { label: '유효 필증', count: null, icon: CircleCheck, tone: 'normal', rate: '' },
      { label: '만료 필증', count: null, icon: TriangleAlert, tone: 'stopped' },
    ]
  }
  const { issued, valid, expired } = demoMode ? ADMIN_CERTIFICATE_TOTALS : {
    issued: data.todayIssuedCount, valid: data.validCount, expired: data.expiredCount,
  }
  return [
  { label: '금일 발급', count: issued, icon: Truck, tone: 'normal' },
  {
    label: '유효 필증',
    count: valid,
    icon: CircleCheck,
    tone: 'normal',
    rate: demoMode ? (issued ? ((valid / issued) * 100).toFixed(1) : '0.0') + '%' : data.validRate + '%',
  },
  { label: '만료 필증', count: expired, icon: TriangleAlert, tone: 'stopped' },
  ]
})

// 번호에 있는 공백과 하이픈을 빼서 예시처럼 붙여 입력해도 찾을 수 있게 합니다.
const normalize = (value) => value.replace(/[\s-]/g, '')
const invalidRange = computed(() => Boolean(start.value && end.value && start.value > end.value))
// 기존 날짜·지역·번호 필터의 값을 서버에 직접 전달합니다.
const listing = useApiQuery(() => !demoMode && !invalidRange.value && ({
  fromDate: start.value, toDate: end.value,
  region: regionSearchNames(province.value, district.value),
  keyword: keyword.value, page: page.value - 1, size: PAGE_SIZE,
}), loadCertificates)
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
const total = computed(() => demoMode ? matches.value.length : listing.data.value?.pageInfo.totalElements ?? 0)
const totalPages = computed(() => Math.max(1, demoMode ? Math.ceil(total.value / PAGE_SIZE) : listing.data.value?.pageInfo.totalPages ?? 1))
const pageRows = computed(() =>
  demoMode ? matches.value.slice((page.value - 1) * PAGE_SIZE, page.value * PAGE_SIZE)
    : listing.data.value?.items.map((item) => ({
      date: datePart(item.issuedAt), time: timePart(item.issuedAt),
      plate: item.plateNumber, number: item.certificateNo, facility: item.facilityName, valid: item.status === 'VALID',
    })) ?? [],
)

// 조건을 바꿀 때 이전 페이지 번호 때문에 새 결과가 보이지 않는 상황을 막습니다.
watch([start, end, province, district, demoMode ? query : keyword], () => {
  page.value = 1
}, { flush: 'sync' })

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
            <strong>{{ stat.count == null ? '—' : numberFormat.format(stat.count) }}</strong> 건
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
      <!-- 날짜를 수정할 수 있도록 기간 오류는 검색 조건 영역에 표시합니다. -->
      <InlineFeedback v-if="invalidRange" class="vehicle-register__notice"
        message="발급 시작일은 종료일보다 늦을 수 없습니다." />
    </form>

    <section
      class="vehicle-register__card vehicle-register__results"
      aria-labelledby="admin-certificates-title"
    >
      <header class="vehicle-register__results-header">
        <h2 id="admin-certificates-title">
          소독필증 목록
          <span aria-live="polite">(전체 {{ numberFormat.format(total) }}건)</span>
        </h2>
      </header>
      <ApiQueryStatus :pending="listing.pending.value" :error="listing.error.value" @retry="listing.retry" />
      <div class="vehicle-register__table admin-certificates__table">
        <AppDataTable
          :data="pageRows"
          row-key="number"
          aria-label="관리자 소독필증 목록"
          empty-text="조회 조건에 맞는 소독필증이 없습니다."
        >
          <ElTableColumn label="번호" width="68">
            <template #default="{ $index }">{{ (page - 1) * PAGE_SIZE + $index + 1 }}</template>
          </ElTableColumn>
          <ElTableColumn label="발급 일시" min-width="150">
            <template #default="{ row }">
              <time :datetime="row.date + 'T' + row.time + '+09:00'">{{ displayIssuedAt(row) }}</time>
            </template>
          </ElTableColumn>
          <ElTableColumn prop="plate" label="차량번호" min-width="115" />
          <ElTableColumn prop="number" label="필증번호" min-width="165" />
          <ElTableColumn prop="facility" label="발급 시설" min-width="165" />
          <ElTableColumn label="상태" width="95">
            <template #default="{ row }">
              <span
                class="vehicle-register__badge"
                :class="{ 'vehicle-register__badge--danger': !row.valid }"
                >{{ row.valid ? '유효' : '만료' }}</span
              >
            </template>
          </ElTableColumn>
        </AppDataTable>
      </div>
      <AppPagination
        v-model:current-page="page"
        :page-count="totalPages"
        :disabled="listing.pending.value"
        label="소독필증 목록 페이지"
        always-show
      />
    </section>
  </div>
</template>
