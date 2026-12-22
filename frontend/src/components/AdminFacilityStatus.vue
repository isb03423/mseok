<script setup>
import { computed, nextTick, reactive, ref, watch } from 'vue'
import { RotateCw } from 'lucide-vue-next'
import { ElTableColumn } from 'element-plus'
import { PROVINCES, regionSearchNames } from '../constants/koreanDistricts.js'
import { apiMessage, isDemoMode } from '../api/client.js'
import { displayDateTime, loadAllPages, loadFacilities, syncFacilities } from '../api/operations.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import ApiQueryStatus from './ApiQueryStatus.vue'
import AppDataTable from './AppDataTable.vue'
import InlineFeedback from './InlineFeedback.vue'
import { countFacilityStatuses, displayFacilityStatus } from '../utils/facilityStatus.js'
import { mapCoordinate } from '../utils/kakaoMaps.js'
import KakaoMap from './KakaoMap.vue'

// 화면마다 다른 집계·목록·문구는 부모에서 받습니다. 검색과 지도 선택 동작은 여기에서 같이 관리합니다.
const props = defineProps({
  config: { type: Object, required: true },
  stats: { type: Array, required: true },
  items: { type: Array, required: true },
  states: { type: Object, required: true },
})

const initialFilters = { province: '', query: '' }
// draft는 입력 중인 검색 조건이고, 적용 지역과 검색어를 분리해 이름 검색만으로 지역 API를 다시 호출하지 않습니다.
const draft = reactive({ ...initialFilters })
const appliedProvince = ref('')
const appliedQuery = ref('')
const selectedId = ref('')
const refreshing = ref(false)
const refreshError = ref('')
const table = ref(null)
const catalogProvinces = ref([])
// 공통 시·도와 서버가 반환한 시설 소재지를 합쳐 검색 선택지를 만듭니다.
const provinces = computed(() => [...new Set([...PROVINCES, ...catalogProvinces.value])])
const fmt = new Intl.NumberFormat('ko-KR')

const demoMode = isDemoMode()
const facilityType = props.config.variant ? 'CHECKPOINT' : 'DISINFECTION_HUB'
const catalog = useApiQuery(() => !demoMode && ({
  region: regionSearchNames(appliedProvince.value), facilityType,
}), (params, signal) => loadAllPages(loadFacilities, params, signal))
const stateLabels = {
  inspection: { label: '점검 중', summary: '점검 중' },
  ...props.states,
}
// 지도 범례는 마커와 표에 쓰는 운영 상태를 같은 순서와 색으로 표시합니다.
const legendStatuses = ['normal', 'inspection', 'stopped']
const lastSyncedAt = computed(() => catalog.data.value?.lastSyncedAt)
// 원본 목록에 추가된 시도도 검색 메뉴에 반영하고, 조회 중에는 기존 선택지를 유지합니다.
watch(() => catalog.data.value?.catalogProvinces, (names) => {
  if (names) catalogProvinces.value = names
})
// 종합현황과 같은 표시 상태를 사용해 목록, 지도, 집계에서 시설 상태를 일치시킵니다.
const regionalFacilities = computed(() => catalog.data.value?.items.map((item) => ({
  id: item.facilityId, name: item.facilityName, province: item.region, district: '',
  count: item.todayCount, status: displayFacilityStatus(item), inspectedAt: item.lastInspectedDate ?? '—',
  address: item.address, hours: item.operatingHours, phone: item.publicContactPhone,
})) ?? [])

// 이름이나 주소 검색은 목록과 지도에만 적용하고, 상단 카드에는 같은 지역의 전체 시설을 집계합니다.
const cards = computed(() => {
  if (demoMode) return props.stats
  const data = catalog.data.value?.summary
  // 로딩 중에도 시설·초소 상단 운영 집계 카드 뼈대를 그대로 표시합니다.
  if (!data) return props.stats.map((stat) => ({ ...stat, count: null, rate: '' }))
  const totals = countFacilityStatuses(regionalFacilities.value)
  const rate = data.totalCount ? `${((totals.normal / data.totalCount) * 100).toFixed(1)}%` : ''
  const counts = facilityType === 'CHECKPOINT'
    ? [data.totalCount, totals.normal, totals.stopped, data.todayProcessedCount]
    : [data.totalCount, totals.normal, totals.inspection, totals.stopped]
  return props.stats.map((stat, index) => ({
    ...stat, count: counts[index], rate: index === 1 ? rate : '',
  }))
})

// 지역의 모든 페이지를 받은 뒤 기존 API 검색 조건과 같이 시설명과 주소를 비교합니다.
const facilities = computed(() => {
  const province = appliedProvince.value
  const query = appliedQuery.value
  if (!demoMode) {
    const keyword = query.toLowerCase()
    return regionalFacilities.value.filter((item) =>
      item.name.toLowerCase().includes(keyword) || item.address?.toLowerCase().includes(keyword),
    )
  }
  return props.items.filter(
    (item) =>
      (!province || item.province === province) &&
      item.name.replace(/\s/g, '').includes(query.replace(/\s/g, '')),
  )
})
// 표에 표시된 시설 ID로 마커를 찾아 검색 결과와 예시 상태를 지도에서도 일치시킵니다.
const markerTone = facilityType === 'CHECKPOINT' ? 'checkpoint' : 'hub'
const markers = computed(() => {
  const coordinates = new Map(catalog.data.value?.mapMarkers.map((item) => [item.facilityId, item]))
  return facilities.value.flatMap((item) => {
    const point = mapCoordinate(demoMode ? item : coordinates.get(item.id))
    return point ? [{
      ...point, id: item.id, label: '지도 ' + item.name, tone: markerTone, status: item.status,
      title: item.name + ' · ' + (stateLabels[item.status]?.summary ?? '상태 미확인'),
    }] : []
  })
})

watch([appliedProvince, appliedQuery], resetSelection)

function search() {
  appliedProvince.value = draft.province
  appliedQuery.value = draft.query
}

function resetFilters() {
  Object.assign(draft, initialFilters)
  search()
}

// 저장이 끝난 뒤 현재 검색 조건을 다시 조회하므로 실패해도 이미 표시한 시설은 남습니다.
async function refreshFacilities() {
  if (refreshing.value) return
  refreshing.value = true
  refreshError.value = ''
  try {
    // 시연 자료는 현재 목록을 다시 표시하고 실제 시설 목록만 동기화 API를 호출합니다.
    if (!demoMode) await syncFacilities(facilityType)
    resetSelection()
    catalog.retry()
  } catch (failure) {
    refreshError.value = apiMessage(failure, '공공데이터를 새로 불러오지 못했습니다.')
  } finally {
    refreshing.value = false
  }
}

function resetSelection() {
  selectedId.value = ''
  table.value?.resetScroll?.()
}

// 지도에서 시설을 고르면 같은 시설의 행을 강조하고, ElTable 본문 영역 안에서 해당 행이 보이도록 스크롤합니다.
async function selectFacility(id, fromMap = false) {
  selectedId.value = selectedId.value === id ? '' : id
  if (!fromMap || !selectedId.value) return
  await nextTick()
  const index = facilities.value.findIndex((item) => item.id === id)
  if (index >= 0) table.value?.scrollToRow?.(index)
}

function facilityRowClass({ row }) {
  return selectedId.value === row.id ? 'facility-overview__selected' : ''
}

</script>

<template>
  <div class="vehicle-register facility-overview" :class="config.variant">
    <div class="facility-overview__toolbar">
      <p class="overview-intro">{{ config.description }}</p>
      <div class="facility-overview__sync">
        <span v-if="lastSyncedAt" role="status">마지막 갱신 {{ displayDateTime(lastSyncedAt) }}</span>
        <button
          type="button"
          class="gps-panel__button facility-overview__refresh"
          :disabled="refreshing || catalog.pending.value"
          @click="refreshFacilities"
        >
          <RotateCw aria-hidden="true" />
          {{ refreshing ? '갱신 중…' : '새로고침' }}
        </button>
      </div>
    </div>
    <InlineFeedback :message="refreshError" />

    <!-- 상단에는 지역별 운영 집계, 지도 옆에는 필터와 일치하는 시설 목록을 표시합니다. -->
    <div
      class="vehicle-register__summary facility-overview__summary"
      :aria-label="config.entity + ' 운영 집계'"
    >
      <article
        v-for="stat in cards"
        :key="stat.title"
        class="vehicle-register__card facility-overview__stat"
        :class="'facility-tone--' + stat.tone"
      >
        <div>
          <h2>{{ stat.title }}</h2>
          <p>
            <strong>{{ stat.count == null ? '—' : fmt.format(stat.count) }}</strong> {{ stat.unit ?? '개소' }}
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

    <!-- 차량 출입 이력 조회와 같은 상단 조회 조건 카드로 지도와 목록을 함께 필터링합니다. -->
    <form
      class="vehicle-register__card vehicle-register__filters vehicle-visits__filters vehicle-visits__filters--facility"
      role="search"
      :aria-label="config.entity + ' 조회조건'"
      @submit.prevent="search"
    >
      <label
        >지역
        <select v-model="draft.province" aria-label="시설 지역">
          <option value="">전체 지역</option>
          <option v-for="name in provinces" :key="name">{{ name }}</option>
        </select>
      </label>
      <label
        >{{ config.nameColumn }}
        <input
          v-model.trim="draft.query"
          type="search"
          :aria-label="config.searchLabel"
          :placeholder="config.nameColumn + '을 입력하세요.'"
        />
      </label>
      <div class="vehicle-visits__actions">
        <button class="vehicle-register__submit" type="submit">조회</button>
        <button class="vehicle-visits__reset" type="button" @click="resetFilters">초기화</button>
      </div>
    </form>

    <div class="facility-overview__body">
      <section
        class="vehicle-register__card facility-overview__map-card"
        :aria-label="config.entity + ' 위치 분포도'"
      >
        <div class="facility-overview__map">
          <KakaoMap
            :label="config.entity + ' 지도'"
            :markers="markers"
            :selected-id="selectedId"
            interactive
            facility-markers
            @select="selectFacility($event, true)"
          />
          <p v-if="!markers.length && !catalog.pending.value" class="kakao-map__notice">
            표시할 {{ config.emptySubject }} 없습니다.
          </p>
        </div>
        <div
          v-if="config.showLegend"
          class="facility-overview__legend"
          aria-label="지도 운영 상태 범례"
        >
          <span v-for="status in legendStatuses" :key="status" :class="'facility-tone--' + status">
            <i class="facility-overview__legend-dot" aria-hidden="true"></i>{{ stateLabels[status]?.label }}
          </span>
        </div>
      </section>

      <section
        class="vehicle-register__card facility-overview__results"
        aria-labelledby="facility-results-title"
      >
        <header class="vehicle-register__results-header">
          <h2 id="facility-results-title">
            {{ config.entity }} 목록
            <span aria-live="polite">(전체 {{ fmt.format(facilities.length) }}건)</span>
          </h2>
        </header>
        <ApiQueryStatus :pending="catalog.pending.value" :error="catalog.error.value" @retry="catalog.retry" />
        <div class="app-grid-body vehicle-register__table facility-overview__table">
          <AppDataTable
            ref="table"
            :data="facilities"
            row-key="id"
            :current-row-key="selectedId"
            :aria-label="config.entity + ' 목록'"
            :empty-text="'검색 조건에 맞는 ' + config.emptySubject + ' 없습니다.'"
            :row-class-name="facilityRowClass"
            height="100%"
            clickable
            @row-click="(row) => selectFacility(row.id)"
          >
            <ElTableColumn :label="config.nameColumn" min-width="140">
              <template #default="{ row }">
                <span class="app-data-table__primary">{{ row.name }}</span>
              </template>
            </ElTableColumn>
            <ElTableColumn label="주소" min-width="180">
              <template #default="{ row }">{{ row.address || '—' }}</template>
            </ElTableColumn>
            <ElTableColumn label="운영 상태" min-width="115" align="center">
              <template #default="{ row }">
                <span class="facility-overview__badge" :class="'facility-tone--' + row.status">{{
                  stateLabels[row.status]?.label ?? '—'
                }}</span>
                <small v-if="row.hours" class="facility-overview__detail">{{ row.hours }}</small>
                <small v-if="row.phone" class="facility-overview__detail">{{ row.phone }}</small>
              </template>
            </ElTableColumn>
            <ElTableColumn :label="config.countColumn" width="105">
              <template #default="{ row }">{{ fmt.format(row.count) }}{{ config.countUnit }}</template>
            </ElTableColumn>
            <ElTableColumn prop="inspectedAt" label="최근 점검일" width="110" />
          </AppDataTable>
        </div>
      </section>
    </div>
  </div>
</template>
