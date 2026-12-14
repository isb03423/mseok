<!-- 관리자/거점소독시설 관리자의 차량 등록 정보확인 화면 -->

<script setup>
import { computed, nextTick, reactive, ref } from 'vue'
import {
  ChevronLeft,
  ChevronRight,
  CircleCheck,
  ClipboardList,
  List,
  Search,
  Satellite,
  TriangleAlert,
  Truck,
  X,
} from 'lucide-vue-next'
import {
  ADMIN_VEHICLES,
  ADMIN_VEHICLE_SUMMARY,
  getAdminVehicleDemoVisits,
} from '../api/adminVehicleDemo.js'
import { DISTRICTS_BY_PROVINCE } from '../constants/koreanDistricts.js'

// 전국 집계 카드는 통합 관리자에게만 표시합니다. 검색과 차량 상세는 두 역할에서 같은 코드를 사용합니다.
defineProps({ showSummary: { type: Boolean, default: true } })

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
const fields = [
  {
    key: 'type',
    label: '차종',
    any: '전체 차종',
    options: [...new Set(ADMIN_VEHICLES.map((row) => row.type))],
  },
  {
    key: 'purpose',
    label: '차량 용도',
    any: '전체 용도',
    options: [...new Set(ADMIN_VEHICLES.map((row) => row.purpose))],
  },
  { key: 'status', label: '등록 상태', any: '등록 상태 전체', options: ['등록', '확인 필요'] },
  { key: 'gps', label: 'GPS 장착', any: 'GPS 전체', options: ['장착', '미장착'] },
]
const sort = ref('recent')
const page = ref(1)
const selectedId = ref('')
const detailHeading = ref(null)
const error = ref('')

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
const totalPages = computed(() => Math.max(1, Math.ceil(matches.value.length / PAGE_SIZE)))
const pageRows = computed(() =>
  matches.value.slice((page.value - 1) * PAGE_SIZE, page.value * PAGE_SIZE),
)
const selected = computed(() => pageRows.value.find((row) => row.id === selectedId.value))
const visits = computed(() => (selected.value ? getAdminVehicleDemoVisits(selected.value.id) : []))

const formatDate = (value) => value.replaceAll('-', '.')
const gpsLabel = (gps) => (gps ? '장착' : '미장착')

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

// 상세를 닫으면 열었던 행의 버튼으로 키보드 포커스를 돌려줍니다.
async function closeDetail() {
  const id = selectedId.value
  selectedId.value = ''
  await nextTick()
  document.getElementById('vehicle-result-' + id)?.focus()
}
</script>

<template>
  <div class="vehicle-register vehicle-register--fill-results">
    <p class="overview-intro">전국 축산관계차량의 등록 정보 및 GPS 장착 현황을 조회합니다.</p>

    <!-- 상단 전국 집계와 아래의 시연용 검색 결과 건수는 각각 따로 표시합니다. -->
    <div v-if="showSummary" class="vehicle-register__summary" aria-label="차량 등록 현황">
      <article
        v-for="card in ADMIN_VEHICLE_SUMMARY"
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
        <select
          v-for="field in fields"
          :key="field.key"
          v-model="draft[field.key]"
          :aria-label="field.label"
        >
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
      </div>
      <p v-if="error" class="vehicle-register__notice" role="alert">{{ error }}</p>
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
            <span aria-live="polite">총 {{ matches.length.toLocaleString('ko-KR') }}건</span>
          </h2>
          <label
            >정렬기준
            <select v-model="sort" @change="changePage(1)">
              <option value="recent">등록일 최신순</option>
              <option value="oldest">등록일 오래된순</option>
            </select>
          </label>
        </header>
        <!-- 페이지당 최대 행 수로 표의 높이를 나눠 마지막 페이지의 행도 같은 높이로 표시합니다. -->
        <div class="vehicle-register__table" :style="{ '--vehicle-result-rows': PAGE_SIZE + 1 }">
          <table aria-label="차량 등록 정보 조회결과">
            <thead>
              <tr>
                <th scope="col">번호</th>
                <th scope="col">차량번호</th>
                <th scope="col">차종</th>
                <th scope="col">차량 용도</th>
                <th scope="col">등록 지역</th>
                <th scope="col">GPS 장착</th>
                <th scope="col">등록 상태</th>
                <th scope="col">등록일</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="(row, index) in pageRows"
                :key="row.id"
                :class="{ 'vehicle-register__selected': selectedId === row.id }"
                @click="toggleDetail(row.id)"
              >
                <td>{{ (page - 1) * PAGE_SIZE + index + 1 }}</td>
                <th scope="row">
                  <!-- 행은 마우스로 선택하고, 차량번호 버튼은 키보드로 같은 동작을 실행할 수 있습니다. -->
                  <button
                    :id="'vehicle-result-' + row.id"
                    class="vehicle-register__row-button"
                    type="button"
                    :aria-expanded="selectedId === row.id"
                    :aria-controls="selectedId === row.id ? 'vehicle-register-detail' : undefined"
                    @click.stop="toggleDetail(row.id)"
                  >
                    {{ row.plate }}
                  </button>
                </th>
                <td>{{ row.type }}</td>
                <td>{{ row.purpose }}</td>
                <td>{{ row.region }}</td>
                <td>
                  <span
                    class="vehicle-register__badge"
                    :class="{ 'vehicle-register__badge--danger': !row.gps }"
                    >{{ gpsLabel(row.gps) }}</span
                  >
                </td>
                <td>
                  <span
                    class="vehicle-register__badge"
                    :class="{ 'vehicle-register__badge--pending': row.status !== '등록' }"
                    >{{ row.status }}</span
                  >
                </td>
                <td>{{ formatDate(row.date) }}</td>
              </tr>
              <tr v-if="!pageRows.length">
                <td colspan="8" class="vehicle-register__empty">
                  조회 조건에 맞는 차량이 없습니다.
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <nav
          v-if="totalPages > 1"
          class="vehicle-register__pagination"
          aria-label="조회결과 페이지"
        >
          <button
            type="button"
            aria-label="이전 페이지"
            :disabled="page === 1"
            @click="changePage(page - 1)"
          >
            <ChevronLeft />
          </button>
          <button
            v-for="number in totalPages"
            :key="number"
            type="button"
            :aria-current="page === number ? 'page' : undefined"
            @click="changePage(number)"
          >
            {{ number }}
          </button>
          <button
            type="button"
            aria-label="다음 페이지"
            :disabled="page === totalPages"
            @click="changePage(page + 1)"
          >
            <ChevronRight />
          </button>
        </nav>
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
            <li v-for="visit in visits" :key="visit.type">
              <strong>{{ visit.type }}</strong><span>{{ visit.content }}</span
              ><time>{{ visit.time }}</time>
            </li>
          </ul>
          <p v-else>최근 이력이 없습니다.</p>
        </div>
      </section>
    </div>
  </div>
</template>
