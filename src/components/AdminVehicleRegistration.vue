<!-- 통합 관리자의 차량 등록 정보 조회 화면 -->

<script setup>
import { computed, nextTick, reactive, ref } from 'vue'
import {
  CircleCheck,
  ClipboardList,
  List,
  Satellite,
  TriangleAlert,
  Truck,
} from 'lucide-vue-next'
import { ElTableColumn } from 'element-plus'
import {
  ADMIN_VEHICLES,
  ADMIN_VEHICLE_SUMMARY,
  getAdminVehicleDemoVisits,
} from '../api/adminVehicleDemo.js'
import { DISTRICTS_BY_PROVINCE, regionSearchNames } from '../constants/koreanDistricts.js'
import { isDemoMode } from '../api/client.js'
import {
  datePart,
  displayDateTime,
  loadVehicle,
  loadVehicleVisits,
  loadVehicles,
  vehicleStatusLabels,
  vehicleTypes,
} from '../api/operations.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import ApiQueryStatus from './ApiQueryStatus.vue'
import AppDataTable from './AppDataTable.vue'
import AppPagination from './AppPagination.vue'
import InlineFeedback from './InlineFeedback.vue';

const demoMode = isDemoMode()

const PAGE_SIZE = 10
const summaryIcons = { truck: Truck, normal: CircleCheck, gps: Satellite, alert: TriangleAlert }
const initialFilters = {
  province: '',
  district: '',
  purpose: '',
  status: '',
  gps: '',
  query: '',
  from: '',
  to: '',
}

// 폼에서 수정하는 값과 실제 조회에 적용한 값을 구분합니다. 조회 버튼을 누를 때만 조건이 반영됩니다.
const draft = reactive({ ...initialFilters })
const filters = ref({ ...initialFilters })
// 상위 시·도가 바뀌면 해당 시·군·구 목록을 다시 계산합니다. 빈 목록은 하위 선택을 비활성화합니다.
const provinces = Object.keys(DISTRICTS_BY_PROVINCE)
const districts = computed(() => {
  const names = DISTRICTS_BY_PROVINCE[draft.province]
  return names ? names.split(' ') : []
})
// 실행 모드와 관계없이 동일한 용도·등록 상태 선택지를 제공합니다.
const purposeOptions = Object.values(vehicleTypes)
const statusOptions = Object.values(vehicleStatusLabels)
const gpsOptions = ['장착', '미장착']
const sort = ref('recent')
const page = ref(1)
const selectedId = ref('')
const detailHeading = ref(null)
const error = ref('')

// 화면은 페이지 번호를 1부터 표시하지만, Spring 조회에는 0부터 시작하는 번호를 보냅니다.
const findCode = (labels, label) => Object.keys(labels).find((code) => labels[code] === label)
const listing = useApiQuery(() => {
  if (demoMode) return null
  // 선택한 시·도 또는 시·군·구를 기존 지역 조회 파라미터로 전달합니다.
  const { query, province, district, purpose, status, gps, from, to } = filters.value
  return {
    plateNumber: query, region: district || regionSearchNames(province),
    vehicleType: findCode(vehicleTypes, purpose),
    status: findCode(vehicleStatusLabels, status), gpsEquipped: gps ? gps === '장착' : undefined,
    registeredFrom: from, registeredTo: to, sort: sort.value === 'oldest' ? 'registeredAt,asc' : 'registeredAt,desc',
    page: page.value - 1, size: PAGE_SIZE,
  }
}, loadVehicles)
// 결과 표와 상세정보에 표시할 항목만 변환합니다.
const mapVehicle = (item) => ({
  id: item.vehicleId, plate: item.plateNumber,
  purpose: vehicleTypes[item.vehicleType] ?? item.vehicleType ?? '—',
  gps: item.gpsEquipped, status: vehicleStatusLabels[item.status] ?? '—', date: datePart(item.registeredAt),
  owner: item.ownerName ?? '—', phone: item.maskedOwnerPhone ?? '—',
  lastGps: item.gpsLastReceivedAt ? displayDateTime(item.gpsLastReceivedAt) : '',
})
const summary = computed(() => {
  if (demoMode) return ADMIN_VEHICLE_SUMMARY
  const data = listing.data.value?.summary
  // 로딩 중에도 상단 차량 등록 요약 카드 영역을 유지해 레이아웃 이동을 막습니다.
  if (!data) return ADMIN_VEHICLE_SUMMARY.map((card) => ({ ...card, count: '—', rate: '' }))
  const counts = [data.totalCount, data.activeCount, data.gpsEquippedCount, data.needsCheckCount]
  const rates = ['', data.activeRate, data.gpsEquippedRate, data.needsCheckRate]
  return ADMIN_VEHICLE_SUMMARY.map((card, index) => ({
    ...card, count: counts[index].toLocaleString('ko-KR'),
    rate: rates[index] === '' ? '' : rates[index] + '%',
  }))
})

// 차량번호는 공백을 빼고 비교합니다. 날짜 입력은 YYYY-MM-DD이므로 같은 형식끼리 순서를 비교할 수 있습니다.
const normalizePlate = (value) => value.replace(/\s/g, '')
const matches = computed(() => {
  const { query, from, to, gps, ...choices } = filters.value
  return ADMIN_VEHICLES.filter(
    (row) =>
      Object.entries(choices).every(([key, value]) => !value || row[key] === value) &&
      (!query || normalizePlate(row.plate).includes(normalizePlate(query))) &&
      (!gps || row.gps === (gps === '장착')) &&
      (!from || row.date >= from) &&
      (!to || row.date <= to),
  ).sort((left, right) =>
    sort.value === 'oldest'
      ? left.date.localeCompare(right.date)
      : right.date.localeCompare(left.date),
  )
})
const resultCount = computed(() => demoMode ? matches.value.length : listing.data.value?.pageInfo.totalElements ?? 0)
const totalPages = computed(() => Math.max(1, demoMode ? Math.ceil(resultCount.value / PAGE_SIZE) : listing.data.value?.pageInfo.totalPages ?? 1))
const pageRows = computed(() =>
  demoMode ? matches.value.slice((page.value - 1) * PAGE_SIZE, page.value * PAGE_SIZE)
    : listing.data.value?.items.map(mapVehicle) ?? [],
)
// 목록에 데이터가 있으면 선택한 행이 없거나 바뀔 때 맨 위 행을 자동으로 선택합니다.
const selectedRow = computed(
  () => pageRows.value.find((row) => row.id === selectedId.value) ?? pageRows.value[0] ?? null,
)
const activeId = computed(() => selectedRow.value?.id ?? '')
const details = useApiQuery(
  () => !demoMode && activeId.value,
  async (id, signal) => {
    const [vehicle, history] = await Promise.all([
      loadVehicle(id, signal), loadVehicleVisits(id, { size: 5 }, signal),
    ])
    return { vehicle, history: history.items }
  },
)
const selected = computed(() => {
  if (!selectedRow.value) return null
  if (!demoMode && details.data.value?.vehicle?.vehicleId === selectedRow.value.id) {
    return mapVehicle(details.data.value.vehicle)
  }
  return selectedRow.value
})
const visits = computed(() => demoMode
  ? (selected.value ? getAdminVehicleDemoVisits(selected.value.id) : [])
  : details.data.value?.history.map((item) => ({
    id: item.entryId, facilityName: item.facilityName, certificateNo: item.certificateNo,
    time: displayDateTime(item.enteredAt),
  })) ?? [],
)

const formatDate = (value) => value.replaceAll('-', '.')
const gpsLabel = (gps) => (gps ? '장착' : '미장착')

function resetFilters() {
  Object.assign(draft, initialFilters)
  filters.value = { ...initialFilters }
  error.value = ''
  page.value = 1
  selectedId.value = ''
}

function search() {
  if (draft.from && draft.to && draft.from > draft.to) {
    error.value = '등록 시작일은 종료일보다 늦을 수 없습니다.'
    return
  }
  error.value = ''
  filters.value = { ...draft }
  changePage(1)
}

// 페이지나 정렬이 바뀌면 새 목록의 첫 행이 자동 선택되도록 직전 수동 선택을 비웁니다.
function changePage(next) {
  page.value = next
  selectedId.value = ''
}

// 같은 행을 다시 선택해도 선택이 해제되지 않고 항상 선택한 차량의 상세를 유지합니다.
async function selectDetail(vehicleId) {
  if (activeId.value === vehicleId) return
  selectedId.value = vehicleId
  await nextTick()
  detailHeading.value?.focus({ preventScroll: true })
}
</script>

<template>
  <div class="vehicle-register vehicle-register--fill-results">
    <p class="overview-intro">전국 축산관계차량의 등록 정보 및 GPS 장착 현황을 조회합니다.</p>
    <ApiQueryStatus :pending="listing.pending.value" :error="listing.error.value" @retry="listing.retry" />

    <!-- 상단 전국 집계와 아래의 시연용 검색 결과 건수는 각각 따로 표시합니다. -->
    <!-- 통합 관리자 화면은 전국 차량 등록 집계를 표시합니다. -->
    <div class="vehicle-register__summary" aria-label="차량 등록 현황">
      <article
        v-for="card in summary"
        :key="card.label"
        class="vehicle-register__card"
        :class="'vehicle-register__summary--' + card.mark"
      >
        <span class="vehicle-register__mark"
          ><component :is="summaryIcons[card.mark]" aria-hidden="true"
        /></span>
        <div>
          <h2>{{ card.label }}</h2>
          <p>
            <strong>{{ card.count }}</strong> 대 <small v-if="card.rate">({{ card.rate }})</small>
          </p>
        </div>
      </article>
    </div>

    <!-- 차량 출입 이력 조회와 같은 라벨형 조회 조건 배치를 사용합니다. -->
    <form
      class="vehicle-register__card vehicle-register__filters vehicle-visits__filters"
      @submit.prevent="search"
    >
      <div class="vehicle-visits__range" role="group" aria-label="등록 기간">
        <span>등록 기간</span>
        <input v-model="draft.from" type="date" aria-label="등록 시작일" />
        <span aria-hidden="true">~</span>
        <input v-model="draft.to" type="date" aria-label="등록 종료일" />
      </div>
      <!-- 다른 시·도를 고르면 이전 시·군·구가 새 조회에 섞이지 않도록 바로 지웁니다. -->
      <label
        >시·도
        <select v-model="draft.province" aria-label="시·도" @change="draft.district = ''">
          <option value="">전체 시·도</option>
          <option v-for="province in provinces" :key="province">{{ province }}</option>
        </select>
      </label>
      <label
        >시·군·구
        <select v-model="draft.district" aria-label="시·군·구" :disabled="!districts.length">
          <option value="">
            {{ draft.province && !districts.length ? '하위 시·군·구 없음' : '전체 시·군·구' }}
          </option>
          <option v-for="district in districts" :key="district">{{ district }}</option>
        </select>
      </label>
      <label
        >차량 용도
        <select v-model="draft.purpose" aria-label="차량 용도">
          <option value="">전체 용도</option>
          <option v-for="option in purposeOptions" :key="option">{{ option }}</option>
        </select>
      </label>
      <label
        >차량번호
        <input
          v-model.trim="draft.query"
          type="search"
          aria-label="차량번호"
          placeholder="차량번호를 입력하세요."
        />
      </label>
      <label
        >등록 상태
        <select v-model="draft.status" aria-label="등록 상태">
          <option value="">전체</option>
          <option v-for="option in statusOptions" :key="option">{{ option }}</option>
        </select>
      </label>
      <label
        >GPS 장착
        <select v-model="draft.gps" aria-label="GPS 장착">
          <option value="">전체</option>
          <option v-for="option in gpsOptions" :key="option">{{ option }}</option>
        </select>
      </label>
      <div class="vehicle-visits__actions">
        <button class="vehicle-register__submit" type="submit">조회</button>
        <button class="vehicle-visits__reset" type="button" @click="resetFilters">초기화</button>
      </div>
      <!-- 조회 조건의 오류는 조건 입력과 함께 확인할 수 있게 표시합니다. -->
      <InlineFeedback class="vehicle-register__notice" :message="error" />
    </form>

    <!-- 목록에 차량이 있으면 첫 행을 자동 선택해 상세 패널을 함께 표시합니다. -->
    <div class="vehicle-register__body" :class="{ 'vehicle-register__body--expanded': selected }">
      <section
        class="vehicle-register__card vehicle-register__results"
        aria-labelledby="vehicle-results-title"
      >
        <header class="vehicle-register__results-header">
          <h2 id="vehicle-results-title">
            <List aria-hidden="true" />
            조회결과
            <span aria-live="polite">총 {{ resultCount.toLocaleString('ko-KR') }}건</span>
          </h2>
          <label
            >정렬기준
            <select v-model="sort" @change="changePage(1)">
              <option value="recent">등록일 최신순</option>
              <option value="oldest">등록일 오래된순</option>
            </select>
          </label>
        </header>
        <div class="app-grid-body vehicle-register__table">
          <AppDataTable
            :data="pageRows"
            row-key="id"
            :current-row-key="activeId"
            aria-label="차량 등록 정보 조회결과"
            empty-text="조회 조건에 맞는 차량이 없습니다."
            :row-class-name="({ row }) => (activeId === row.id ? 'vehicle-register__selected is-selected' : '')"
            height="100%"
            clickable
            @row-click="(row) => selectDetail(row.id)"
          >
            <!-- 각 열에 최소 너비를 두어 표가 넓어질 때 여유 공간을 모든 열에 배분합니다. -->
            <ElTableColumn label="번호" min-width="64">
              <template #default="{ $index }">{{ (page - 1) * PAGE_SIZE + $index + 1 }}</template>
            </ElTableColumn>
            <ElTableColumn label="차량번호" min-width="115">
              <template #default="{ row }">
                <span class="app-data-table__primary">{{ row.plate }}</span>
              </template>
            </ElTableColumn>
            <ElTableColumn prop="purpose" label="차량 용도" min-width="120" />
            <ElTableColumn label="GPS 장착" min-width="96">
              <template #default="{ row }">
                <span
                  class="vehicle-register__badge"
                  :class="{ 'vehicle-register__badge--danger': !row.gps }"
                  >{{ gpsLabel(row.gps) }}</span
                >
              </template>
            </ElTableColumn>
            <ElTableColumn label="등록 상태" min-width="96">
              <template #default="{ row }">
                <span
                  class="vehicle-register__badge"
                  :class="{ 'vehicle-register__badge--pending': row.status !== '등록' }"
                  >{{ row.status }}</span
                >
              </template>
            </ElTableColumn>
            <ElTableColumn label="등록일" min-width="110">
              <template #default="{ row }">{{ formatDate(row.date) }}</template>
            </ElTableColumn>
          </AppDataTable>
        </div>
        <AppPagination
          :current-page="page"
          :page-count="totalPages"
          :disabled="listing.pending.value"
          label="조회결과 페이지"
          @change="changePage"
        />
      </section>

      <section
        v-if="selected"
        id="vehicle-register-detail"
        class="vehicle-register__card vehicle-register__detail"
        aria-labelledby="vehicle-detail-title"
      >
        <header class="vehicle-register__results-header">
          <h2 id="vehicle-detail-title" ref="detailHeading" tabindex="-1">
            <Truck aria-hidden="true" /> 차량 상세정보
          </h2>
        </header>
        <ApiQueryStatus :pending="details.pending.value" :error="details.error.value" @retry="details.retry" />
        <div class="vehicle-register__detail-plate">
          <div>
            <span>차량번호</span><strong>{{ selected.plate }}</strong>
          </div>
          <span
            class="vehicle-register__badge"
            :class="{ 'vehicle-register__badge--pending': selected.status !== '등록' }"
            >{{ selected.status }}</span
          >
        </div>
        <dl class="vehicle-register__properties">
          <div>
            <dt>차량 용도</dt>
            <dd>{{ selected.purpose }}</dd>
          </div>
          <div>
            <dt>등록일</dt>
            <dd>{{ formatDate(selected.date) }}</dd>
          </div>
          <div>
            <dt>GPS 장착</dt>
            <dd>
              <span
                class="vehicle-register__badge"
                :class="{ 'vehicle-register__badge--danger': !selected.gps }"
                >{{ gpsLabel(selected.gps) }}</span
              >
            </dd>
          </div>
          <div>
            <dt>GPS 최종 수신</dt>
            <dd>{{ selected.lastGps || '기록 없음' }}</dd>
          </div>
          <div>
            <dt>소유자</dt>
            <dd>{{ selected.owner }}</dd>
          </div>
          <div>
            <dt>소유자 연락처</dt>
            <dd>{{ selected.phone }}</dd>
          </div>
        </dl>
        <div class="vehicle-register__history">
          <h3><ClipboardList aria-hidden="true" /> 최근 이력</h3>
          <ul v-if="visits.length">
            <li v-for="visit in visits" :key="visit.id">
              <strong>{{ visit.facilityName }}</strong>
              <span>필증번호 {{ visit.certificateNo || '—' }}</span>
              <time>{{ visit.time }}</time>
            </li>
          </ul>
          <p v-else-if="!details.pending.value && !details.error.value">최근 이력이 없습니다.</p>
        </div>
      </section>
    </div>
  </div>
</template>
