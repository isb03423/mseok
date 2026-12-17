<!-- 관리자/거점소독시설 관리자의 차량 출입 이력조회 화면 -->

<script setup>
import { computed, reactive, ref } from 'vue'
import {
  ChevronsUpDown,
  CircleCheck,
  FileCheck2,
  Layers,
  List,
  TriangleAlert,
  Truck,
} from 'lucide-vue-next'
import { ElTableColumn } from 'element-plus'
import { ADMIN_VEHICLE_VISITS, ADMIN_VISIT_SUMMARY } from '../api/adminVehicleVisitDemo.js'
import { DISTRICTS_BY_PROVINCE, regionSearchNames } from '../constants/koreanDistricts.js'
import { isDemoMode } from '../api/client.js'
import { facilityLabel, kstDateTime, loadVisits, vehicleTypes } from '../api/operations.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import ApiQueryStatus from './ApiQueryStatus.vue'
import AppDataTable from './AppDataTable.vue'
import AppPagination from './AppPagination.vue'
import InlineFeedback from './InlineFeedback.vue';

// 두 역할이 검색과 목록을 공유하고, 통합 관리자에게만 전국 집계 카드를 표시합니다.
const props = defineProps({ showSummary: { type: Boolean, default: true } })
const demoMode = isDemoMode()

const PAGE_SIZE = 10
const icons = { truck: Truck, check: FileCheck2, alert: TriangleAlert, total: Layers }
const defaults = {
  from: demoMode ? '2026-12-01T00:00' : '',
  to: demoMode ? '2026-12-10T23:59' : '',
  facilityType: '',
  region: '',
  facility: '',
  plate: '',
  status: '',
}
const regions = Object.keys(DISTRICTS_BY_PROVINCE)
const facilityTypes = ['거점소독시설', '통제초소']

// draft에는 입력 중인 값, filters에는 마지막으로 조회 버튼을 눌렀을 때의 조건을 보관합니다.
const draft = reactive({ ...defaults })
const filters = ref({ ...defaults })
const page = ref(1)
const newestFirst = ref(true)
const error = ref('')

// 두 화면은 같은 검색 조건을 사용하며, 시설 관리자의 조회 범위는 서버에서 제한합니다.
const listing = useApiQuery(() => {
  if (demoMode) return null
  const { from, to, facilityType, region, facility, plate, status } = filters.value
  const params = {
    page: page.value - 1, size: PAGE_SIZE, plateNumber: plate,
    from: from && from + ':00+09:00', to: to && to + ':59.999999+09:00',
    disinfectionStatus: status.toUpperCase(),
    sort: newestFirst.value ? 'enteredAt,desc' : 'enteredAt,asc',
  }
  Object.assign(params, { region: regionSearchNames(region), facilityName: facility,
    facilityType: ({ 거점소독시설: 'DISINFECTION_HUB', 통제초소: 'CHECKPOINT' })[facilityType] })
  return params
}, (params, signal) => loadVisits(!props.showSummary, params, signal))
const summary = computed(() => {
  if (demoMode) return ADMIN_VISIT_SUMMARY
  const data = listing.data.value?.summary
  // 로딩 중에도 상단 출입 현황 카드 영역을 유지해 본문이 아래로 밀리지 않게 합니다.
  if (!data) return ADMIN_VISIT_SUMMARY.map((card) => ({ ...card, count: '—', change: '' }))
  const counts = [data.todayCount, data.confirmedCount, data.unconfirmedCount, data.cumulativeCount]
  const changes = [data.todayDiff, data.confirmedDiff, data.unconfirmedDiff]
  return ADMIN_VISIT_SUMMARY.map((card, index) => ({
    ...card, count: counts[index].toLocaleString('ko-KR'),
    change: changes[index] === undefined ? '' : '전일 대비 ' + (changes[index] > 0 ? '+' : '') + changes[index] + '건',
  }))
})

const normalizePlate = (value) => value.replace(/\s/g, '')
const formatTime = (value) => value.replaceAll('-', '.').replace('T', ' ')

// 입력한 종료 시각의 분 전체를 포함하기 위해 초를 자르고 비교합니다.
const results = computed(() => {
  const { from, to, facilityType, region, facility, plate, status } = filters.value
  return ADMIN_VEHICLE_VISITS.filter((visit) => {
    const minute = visit.time.slice(0, 16)
    return (
      (!from || minute >= from) &&
      (!to || minute <= to) &&
      (!facilityType || visit.facilityType === facilityType) &&
      (!region || visit.region === region) &&
      (!facility || visit.facility.includes(facility)) &&
      (!plate || normalizePlate(visit.plate).includes(normalizePlate(plate))) &&
      (!status || visit.confirmed === (status === 'confirmed'))
    )
  }).sort((left, right) =>
    newestFirst.value ? right.time.localeCompare(left.time) : left.time.localeCompare(right.time),
  )
})

const resultCount = computed(() => demoMode ? results.value.length : listing.data.value?.pageInfo.totalElements ?? 0)
const totalPages = computed(() => Math.max(1, demoMode ? Math.ceil(resultCount.value / PAGE_SIZE) : listing.data.value?.pageInfo.totalPages ?? 1))
const pageRows = computed(() =>
  demoMode ? results.value.slice((page.value - 1) * PAGE_SIZE, page.value * PAGE_SIZE) :
    listing.data.value?.items.map((item) => ({
      id: item.entryId, time: kstDateTime(item.enteredAt), plate: item.plateNumber ?? '—',
      vehicleType: vehicleTypes[item.vehicleType] ?? item.vehicleType ?? '—', facility: item.facilityName,
      facilityType: facilityLabel(item.facilityType),
      confirmed: item.disinfectionStatus === 'CONFIRMED',
    })) ?? [],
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
    <ApiQueryStatus :pending="listing.pending.value" :error="listing.error.value" @retry="listing.retry" />

    <!-- 상단은 시안의 전체 집계 예시이며, 목록 위의 건수는 현재 검색된 시연 기록 수입니다. -->
    <div v-if="showSummary" class="vehicle-register__summary" aria-label="차량 출입 현황">
      <article
        v-for="card in summary"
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
      <!-- 잘못된 조회 기간은 기간 입력을 고칠 수 있도록 필터 안에서 안내합니다. -->
      <InlineFeedback class="vehicle-register__notice" :message="error" />
    </form>

    <section
      class="vehicle-register__card vehicle-register__results"
      aria-labelledby="vehicle-visits-title"
    >
      <header class="vehicle-register__results-header">
        <h2 id="vehicle-visits-title">
          <List aria-hidden="true" /> 출입 이력 목록
          <span aria-live="polite">총 {{ resultCount.toLocaleString('ko-KR') }}건</span>
        </h2>
      </header>
      <div class="vehicle-register__table vehicle-visits__table">
        <AppDataTable
          :data="pageRows"
          row-key="id"
          aria-label="차량 출입 이력 목록"
          empty-text="조회 조건에 맞는 출입 이력이 없습니다."
        >
          <ElTableColumn label="번호" width="68">
            <template #default="{ $index }">{{ (page - 1) * PAGE_SIZE + $index + 1 }}</template>
          </ElTableColumn>
          <ElTableColumn min-width="160">
            <template #header>
              <button
                class="vehicle-visits__sort"
                type="button"
                :aria-label="newestFirst ? '출입 일시 내림차순 정렬' : '출입 일시 오름차순 정렬'"
                @click="toggleSort"
              >
                출입 일시 <ChevronsUpDown aria-hidden="true" />
              </button>
            </template>
            <template #default="{ row }">{{ formatTime(row.time) }}</template>
          </ElTableColumn>
          <ElTableColumn prop="plate" label="차량번호" min-width="115" />
          <ElTableColumn prop="vehicleType" label="차종" min-width="115" />
          <ElTableColumn prop="facility" label="시설명" min-width="165" />
          <ElTableColumn label="시설 유형" width="120">
            <template #default="{ row }">
              <span
                class="vehicle-register__badge"
                :class="{ 'vehicle-visits__badge--blue': row.facilityType === '통제초소' }"
                >{{ row.facilityType }}</span
              >
            </template>
          </ElTableColumn>
          <ElTableColumn label="소독 상태" width="110">
            <template #default="{ row }">
              <span
                class="vehicle-register__badge vehicle-visits__status"
                :class="{ 'vehicle-register__badge--danger': !row.confirmed }"
              >
                <component :is="row.confirmed ? CircleCheck : TriangleAlert" aria-hidden="true" />
                {{ row.confirmed ? '확인' : '미확인' }}
              </span>
            </template>
          </ElTableColumn>
        </AppDataTable>
      </div>
      <AppPagination
        v-model:current-page="page"
        :page-count="totalPages"
        :disabled="listing.pending.value"
        label="출입 이력 페이지"
      />
    </section>
  </div>
</template>
