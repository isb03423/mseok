<!-- 통합 관리자의 차량 등록 정보 조회 화면 -->

<script setup>
import { computed, nextTick, reactive, ref, watch } from 'vue'
import {
  CircleCheck,
  ClipboardList,
  List,
  Search,
  Satellite,
  TriangleAlert,
  Truck,
  X,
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
  vehicleClassLabel,
  vehicleClassLabels,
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
  type: '',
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
const vehicleClasses = ref([])
const vehicleClassOrder = Object.keys(vehicleClassLabels)
// 서버가 반환한 차종 코드는 정의된 순서를 우선해 화물차·승합차·트레일러·기타 순으로 정렬합니다.
const orderedVehicleClasses = computed(() =>
  [...vehicleClasses.value].sort((left, right) => {
    const leftIndex = vehicleClassOrder.indexOf(String(left).toUpperCase())
    const rightIndex = vehicleClassOrder.indexOf(String(right).toUpperCase())
    if (leftIndex !== -1 && rightIndex !== -1) return leftIndex - rightIndex
    if (leftIndex !== -1) return -1
    if (rightIndex !== -1) return 1
    return String(left).localeCompare(String(right), 'ko')
  }),
)
const fields = computed(() => [
  {
    key: 'type',
    label: '차종',
    any: '전체 차종',
    options: demoMode
      ? [...new Set(ADMIN_VEHICLES.map((row) => row.type))]
      : [...new Set(orderedVehicleClasses.value.map(vehicleClassLabel))],
  },
  {
    key: 'purpose',
    label: '차량 용도',
    any: '전체 용도',
    options: demoMode ? [...new Set(ADMIN_VEHICLES.map((row) => row.purpose))] : Object.values(vehicleTypes),
  },
  { key: 'status', label: '등록 상태', any: '등록 상태 전체', options: demoMode ? ['등록', '확인 필요'] : Object.values(vehicleStatusLabels) },
  { key: 'gps', label: 'GPS 장착', any: 'GPS 전체', options: ['장착', '미장착'] },
])
const sort = ref('recent')
const page = ref(1)
const selectedId = ref('')
const resultsTable = ref(null)
const detailHeading = ref(null)
const error = ref('')

// 화면은 페이지 번호를 1부터 표시하지만, Spring 조회에는 0부터 시작하는 번호를 보냅니다.
const findCode = (labels, label) => Object.keys(labels).find((code) => labels[code] === label)
const resolveVehicleClass = (label) => {
  if (!label) return undefined
  if (vehicleClasses.value.includes(label)) return label
  return (
    vehicleClasses.value.find((code) => vehicleClassLabel(code) === label) ??
    findCode(vehicleClassLabels, label) ??
    label
  )
}
const listing = useApiQuery(() => {
  if (demoMode) return null
  const { query, province, district, type, purpose, status, gps, from, to } = filters.value
  return {
    plateNumber: query, region: district || regionSearchNames(province), vehicleClass: resolveVehicleClass(type),
    vehicleType: findCode(vehicleTypes, purpose),
    status: findCode(vehicleStatusLabels, status), gpsEquipped: gps ? gps === '장착' : undefined,
    registeredFrom: from, registeredTo: to, sort: sort.value === 'oldest' ? 'registeredAt,asc' : 'registeredAt,desc',
    page: page.value - 1, size: PAGE_SIZE,
  }
}, loadVehicles)
// 서버가 반환한 선택지는 검색을 실행하는 동안에도 유지합니다.
watch(listing.data, (data) => {
  if (!data) return
  vehicleClasses.value = data.availableVehicleClasses ??
    [...new Set([...vehicleClasses.value, ...data.items.map((item) => item.vehicleClass).filter(Boolean)])]
})
const details = useApiQuery(
  () => !demoMode && selectedId.value,
  async (id, signal) => {
    const [vehicle, history] = await Promise.all([
      loadVehicle(id, signal), loadVehicleVisits(id, { size: 5 }, signal),
    ])
    return { vehicle, history: history.items }
  },
)
const mapVehicle = (item) => ({
  id: item.vehicleId, plate: item.plateNumber, type: vehicleClassLabel(item.vehicleClass),
  purpose: vehicleTypes[item.vehicleType] ?? item.vehicleType ?? '—', region: item.region ?? '—',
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
const selected = computed(() => {
  if (!demoMode && details.data.value) return mapVehicle(details.data.value.vehicle)
  return pageRows.value.find((row) => row.id === selectedId.value)
})
const visits = computed(() => demoMode
  ? (selected.value ? getAdminVehicleDemoVisits(selected.value.id) : [])
  : details.data.value?.history.map((item) => ({
    id: item.entryId, type: item.facilityName, content: item.certificateNo ?? '—', time: displayDateTime(item.enteredAt),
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
    error.value = '등록일 시작은 종료일보다 늦을 수 없습니다.'
    return
  }
  error.value = ''
  filters.value = { ...draft }
  changePage(1)
}

// 페이지나 정렬이 바뀌면 이전 행의 상세가 남지 않도록 선택을 해제합니다.
function changePage(next) {
  page.value = next
  selectedId.value = ''
}

async function toggleDetail(vehicleId) {
  selectedId.value = selectedId.value === vehicleId ? '' : vehicleId
  if (!selectedId.value) return
  await nextTick()
  detailHeading.value?.focus()
}

// 상세를 닫으면 열었던 행으로 키보드 포커스를 돌려줍니다.
async function closeDetail() {
  const id = selectedId.value
  selectedId.value = ''
  await nextTick()
  resultsTable.value?.focusRowByKey(id)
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

    <!-- Enter 또는 조회 버튼으로 같은 검색 동작을 실행합니다. 각 선택 상자의 이름은 접근성 레이블로 제공합니다. -->
    <form
      class="vehicle-register__card vehicle-register__filters vehicle-register__filters--registration"
      @submit.prevent="search"
    >
      <div class="vehicle-register__filter-row">
        <h2 class="vehicle-register__filter-title"><Search aria-hidden="true" />조회조건</h2>
        <!-- 다른 시·도를 고르면 이전 시·군·구가 새 조회에 섞이지 않도록 바로 지웁니다. -->
        <select v-model="draft.province" aria-label="시·도" @change="draft.district = ''">
          <option value="">전체 시·도</option>
          <option v-for="province in provinces" :key="province">{{ province }}</option>
        </select>
        <select v-model="draft.district" aria-label="시·군·구" :disabled="!districts.length">
          <option value="">
            {{ draft.province && !districts.length ? '하위 시·군·구 없음' : '전체 시·군·구' }}
          </option>
          <option v-for="district in districts" :key="district">{{ district }}</option>
        </select>
        <select v-for="field in fields" :key="field.key" v-model="draft[field.key]" :aria-label="field.label">
          <option value="">{{ field.any }}</option>
          <option v-for="option in field.options" :key="option">{{ option }}</option>
        </select>
      </div>
      <div class="vehicle-register__search-row">
        <label class="vehicle-register__plate-search">
          <Search aria-hidden="true" />
          <input
            v-model.trim="draft.query"
            type="search"
            aria-label="차량번호"
            placeholder="차량번호를 입력하세요."
          />
        </label>
        <div class="vehicle-register__dates">
          <span>등록일</span>
          <input v-model="draft.from" type="date" aria-label="등록일 시작" />
          <span>~</span>
          <input v-model="draft.to" type="date" aria-label="등록일 종료" />
        </div>
        <button class="vehicle-register__submit" type="submit">조회</button>
        <button class="vehicle-register__reset" type="button" @click="resetFilters">초기화</button>
      </div>
      <!-- 조회 조건의 오류는 조건 입력과 함께 확인할 수 있게 표시합니다. -->
      <InlineFeedback class="vehicle-register__notice" :message="error" />
    </form>

    <!-- 선택한 차량이 있을 때만 상세 패널을 렌더링합니다. 닫으면 결과 카드가 전체 너비를 사용합니다. -->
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
        <div class="vehicle-register__table">
          <AppDataTable
            ref="resultsTable"
            :data="pageRows"
            row-key="id"
            :current-row-key="selectedId"
            aria-label="차량 등록 정보 조회결과"
            empty-text="조회 조건에 맞는 차량이 없습니다."
            :row-class-name="({ row }) => (selectedId === row.id ? 'vehicle-register__selected is-selected' : '')"
            clickable
            @row-click="(row) => toggleDetail(row.id)"
          >
            <ElTableColumn label="번호" width="64">
              <template #default="{ $index }">{{ (page - 1) * PAGE_SIZE + $index + 1 }}</template>
            </ElTableColumn>
            <ElTableColumn label="차량번호" min-width="115">
              <template #default="{ row }">
                <span class="app-data-table__primary">{{ row.plate }}</span>
              </template>
            </ElTableColumn>
            <ElTableColumn prop="type" label="차종" min-width="100" />
            <ElTableColumn prop="purpose" label="차량 용도" min-width="120" />
            <ElTableColumn prop="region" label="등록 지역" min-width="120" />
            <ElTableColumn label="GPS 장착" width="96">
              <template #default="{ row }">
                <span
                  class="vehicle-register__badge"
                  :class="{ 'vehicle-register__badge--danger': !row.gps }"
                  >{{ gpsLabel(row.gps) }}</span
                >
              </template>
            </ElTableColumn>
            <ElTableColumn label="등록 상태" width="96">
              <template #default="{ row }">
                <span
                  class="vehicle-register__badge"
                  :class="{ 'vehicle-register__badge--pending': row.status !== '등록' }"
                  >{{ row.status }}</span
                >
              </template>
            </ElTableColumn>
            <ElTableColumn label="등록일" width="110">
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
          <button type="button" aria-label="차량 상세 닫기" @click="closeDetail">
            <X aria-hidden="true" />
          </button>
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
            <dt>차종</dt>
            <dd>{{ selected.type }}</dd>
          </div>
          <div>
            <dt>차량 용도</dt>
            <dd>{{ selected.purpose }}</dd>
          </div>
          <div>
            <dt>등록 지역</dt>
            <dd>{{ selected.region }}</dd>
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
            <dt>소속(소유자)</dt>
            <dd>{{ selected.owner }}</dd>
          </div>
          <div>
            <dt>연락처</dt>
            <dd>{{ selected.phone }}</dd>
          </div>
        </dl>
        <div class="vehicle-register__history">
          <h3><ClipboardList aria-hidden="true" /> 최근 이력</h3>
          <ul v-if="visits.length">
            <li v-for="visit in visits" :key="visit.id ?? visit.type">
              <strong>{{ visit.type }}</strong><span>{{ visit.content }}</span
              ><time>{{ visit.time }}</time>
            </li>
          </ul>
          <p v-else-if="!details.pending.value && !details.error.value">최근 이력이 없습니다.</p>
        </div>
      </section>
    </div>
  </div>
</template>
