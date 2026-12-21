<!-- 관리자의 차량 이동 경로 조회 화면 -->

<script setup>
import { computed, nextTick, ref, watch } from 'vue'
import {
  CarFront,
  CircleCheck,
  Clock3,
  List,
  MapPin,
  Route,
  Search,
  ShieldCheck,
  SlidersHorizontal,
  TriangleAlert,
  Warehouse,
} from 'lucide-vue-next'
import { ElTableColumn } from 'element-plus'
import { loadDemoPlateCorrection } from '../api/hubPlateDemo.js'
import { DEMO_VEHICLE_TRACKS } from '../api/adminVehicleTrackDemo.js'
import { DISTRICTS_BY_PROVINCE, regionSearchNames } from '../constants/koreanDistricts.js'
import { isDemoMode } from '../api/client.js'
import { getData, kstDateTime, loadVehicles, vehicleStatusLabels } from '../api/operations.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import { useDebouncedSearch } from '../composables/useDebouncedSearch.js'
import ApiQueryStatus from '../components/ApiQueryStatus.vue'
import AppDataTable from '../components/AppDataTable.vue'
import AppPagination from '../components/AppPagination.vue'
import KakaoMap from '../components/KakaoMap.vue'
import { mapCoordinate } from '../utils/kakaoMaps.js'
import InlineFeedback from '../components/InlineFeedback.vue';

const props = defineProps({ initialTarget: { type: Object, default: null } })
const demoMode = isDemoMode()
const target = props.initialTarget
// 탐지에서 진입하면 탐지 발생일의 전체 KST 구간과 연결 차량을 먼저 선택합니다.
const start = ref(target?.date ? `${target.date}T00:00` : demoMode ? '2026-12-10T00:00' : '')
const end = ref(target?.date ? `${target.date}T23:59` : demoMode ? '2026-12-10T23:59' : '')
const selectedVehicle = ref(target
  ? target.id != null ? { id: target.id, plate: target.plate } : null
  : demoMode ? DEMO_VEHICLE_TRACKS[0] : null)
const vehicleId = computed(() => selectedVehicle.value?.id)
const plate = ref(target?.plate && target.plate !== '—' ? target.plate : '')
const keyword = useDebouncedSearch(plate)
const page = ref(1)
const showFilters = ref(Boolean(target))
// 카드 전체 높이에 맞춰 기본 13건, 검색 조건을 펼치면 7건으로 조정해 빈 공간과 페이지 스크롤을 모두 줄입니다.
const pageSize = computed(() => (showFilters.value ? 7 : 13))
watch(pageSize, (next, prev) => {
  page.value = Math.floor(((page.value - 1) * prev) / next) + 1
}, { flush: 'sync' })
const region = ref('')
// 경로 분류 대신 출입 이력에서 계산된 방역 이행 상태를 화면에서 필터링합니다.
const biosecurityFilter = ref('')
const selectedEvent = ref(null)
const eventsTable = ref(null)
const provinces = Object.keys(DISTRICTS_BY_PROVINCE)
const plateKey = (value) => value.replace(/\s/g, '').toUpperCase()

// ISO 형식의 날짜 문자열끼리 비교해 출발 시간이 선택한 조회 기간에 들어오는 경로를 찾습니다.
const invalidRange = computed(() => Boolean(start.value && end.value && start.value > end.value))
// 번호 검색은 목록만 갱신합니다. 새 차량을 선택할 때 경로를 바꾸므로 검색 중에도 현재 경로를 볼 수 있습니다.
watch(keyword, () => { page.value = 1 }, { flush: 'sync' })
const catalog = useApiQuery(() => !demoMode && ({
  page: page.value - 1, size: pageSize.value, plateNumber: keyword.value, gpsEquipped: true,
}), loadVehicles)
const result = useApiQuery(() => !demoMode && !invalidRange.value && vehicleId.value && ({
  id: vehicleId.value, from: start.value && start.value + ':00+09:00',
  to: end.value && end.value + ':59.999999+09:00', region: regionSearchNames(region.value),
}), ({ id, ...params }, signal) => getData('/admin/vehicles/' + id + '/gps-tracks', params, signal))
const demoMatches = computed(() => DEMO_VEHICLE_TRACKS.map((item) =>
  item.id === 'track-hongseong' ? { ...item, plate: loadDemoPlateCorrection() || item.plate } : item,
).filter((item) => plateKey(item.plate).includes(plateKey(keyword.value))))
const vehicles = computed(() => demoMode
  ? demoMatches.value.slice((page.value - 1) * pageSize.value, page.value * pageSize.value)
  : catalog.data.value?.items.map((item) => ({
    id: item.vehicleId, plate: item.plateNumber, registeredAt: item.region ?? '—',
    registration: vehicleStatusLabels[item.status] ?? '—',
  })) ?? [])
const awaitingTarget = ref(Boolean(target && target.id == null && plate.value))
watch([vehicles, () => catalog.pending.value], ([items, pending]) => {
  if (!awaitingTarget.value || pending || catalog.error.value) return
  const matches = items.filter((item) => plateKey(item.plate) === plateKey(target.plate))
  if (matches.length === 1) selectedVehicle.value = matches[0]
  awaitingTarget.value = false
}, { immediate: true })
// 새 페이지를 불러오는 동안 직전 페이지 수를 유지해 페이지 버튼이 사라지지 않게 합니다.
const pageInfo = computed((previous) => catalog.data.value?.pageInfo ?? previous)
const vehicleCount = computed(() => demoMode ? demoMatches.value.length : catalog.data.value?.pageInfo?.totalElements)
const pageCount = computed(() => demoMode ? Math.ceil(demoMatches.value.length / pageSize.value) : pageInfo.value?.totalPages ?? 1)

const track = computed(() => {
  if (invalidRange.value) return null
  if (!demoMode) {
    const data = result.data.value
    if (!data || (!data.coordinates.length && !data.events.length)) return null
    // 화면의 이행 상태 필터는 서버가 판정한 전체 경로 이행 상태와 비교합니다.
    if (biosecurityFilter.value === 'complete' && data.summary.biosecurityStatus !== 'FULFILLED') return null
    if (biosecurityFilter.value === 'review' && data.summary.biosecurityStatus !== 'SUSPECTED') return null
    return {
      completed: data.summary.biosecurityStatus === 'FULFILLED', distance: data.summary.totalDistanceKm,
      points: data.coordinates,
      events: data.events.map((item) => ({
        id: item.seq, time: kstDateTime(item.occurredAt), type: item.eventType || '시설 방문',
        site: item.facilityName, linked: item.biosecurityLinked,
        latitude: item.latitude, longitude: item.longitude,
      })),
    }
  }
  return (
    DEMO_VEHICLE_TRACKS.find((item) => {
      const departure = item.events[0].time
      return (
        item.id === vehicleId.value &&
        (!start.value || departure >= start.value) &&
        (!end.value || departure <= end.value) &&
        (!region.value || item.region === region.value) &&
        (!biosecurityFilter.value || item.completed === (biosecurityFilter.value === 'complete'))
      )
    }) ?? null
  )
})

// 지도, 이벤트, 요약은 같은 경로 객체를 참조합니다. 소요 시간은 시연 기록의 출발·도착 시간 차이입니다.
const events = computed(() => track.value?.events ?? [])
const departure = computed(() => events.value[0])
const arrival = computed(() => events.value.at(-1))
const visits = computed(() => demoMode ? events.value.filter((event) => event.type !== '이동 시작').length : result.data.value?.summary.visitedFacilityCount ?? 0)
const elapsed = computed(() => {
  if (!demoMode) {
    const minutes = result.data.value?.summary.totalDurationMin
    return minutes == null ? '' : Math.floor(minutes / 60) + '시간 ' + minutes % 60 + '분'
  }
  if (!departure.value || !arrival.value) return ''
  const minutes =
    (Date.parse(arrival.value.time + '+09:00') - Date.parse(departure.value.time + '+09:00')) /
    60000
  return `${Math.floor(minutes / 60)}시간 ${minutes % 60}분`
})
const trackPath = computed(() => (track.value?.points ?? []).map(mapCoordinate).filter(Boolean))
const eventTones = { start: 'green', end: 'red', stop: 'blue' }

// 시설 이벤트는 시설 좌표로 표시하고, GPS 경로의 시작점과 끝점도 지도에서 확인할 수 있게 합니다.
const routeMarkers = computed(() => {
  const markers = events.value.flatMap((event, index) => {
    const point = mapCoordinate(event)
    const tone = eventTone(index)
    return point ? [{
      ...point, id: index, label: '지도 ' + event.site, tone: eventTones[tone],
      text: tone === 'start' ? '출발' : tone === 'end' ? '도착' : String(index + 1),
    }] : []
  })
  const path = trackPath.value
  const endpoints = [
    { point: path[0], id: 'gps-start', label: 'GPS 출발점', text: '출발', tone: 'green' },
    { point: path.length > 1 ? path.at(-1) : null, id: 'gps-end', label: 'GPS 도착점', text: '도착', tone: 'red' },
  ]
  for (const { point, ...marker } of endpoints) {
    if (point && !markers.some((item) => item.latitude === point.latitude && item.longitude === point.longitude)) {
      markers.push({ ...point, ...marker, selectable: false })
    }
  }
  return markers
})

const dateText = (time) => time.slice(0, 10).replaceAll('-', '.')
const timeText = (time) => time.slice(11, 16)
const compliance = computed(() => track.value?.completed ? '이행 완료'
  : result.data.value?.summary.biosecurityStatus === 'NONE' ? '출입 기록 없음' : '확인 필요')
const summary = computed(() => [
  {
    label: '총 이동 거리',
    value: track.value ? track.value.distance.toFixed(1) : '–',
    unit: track.value ? 'km' : '',
    icon: CarFront,
  },
  { label: '총 이동 시간', value: elapsed.value || '–', icon: Clock3 },
  {
    label: '방문 시설',
    value: track.value ? visits.value : '–',
    unit: track.value ? '개소' : '',
    icon: Warehouse,
  },
  {
    label: '방역 이행 여부',
    value: track.value ? compliance.value : '–',
    badge: Boolean(track.value),
    icon: ShieldCheck,
  },
])

// 다른 차량이나 조회 조건으로 바꾸면 이전 경로의 이벤트 선택을 해제합니다.
watch([vehicleId, start, end, region, biosecurityFilter], () => { selectedEvent.value = null })

// 행과 지도 마커는 이벤트의 같은 순번을 사용해 양쪽에서 선택 상태가 일치합니다.
function toggleEvent(index) {
  selectedEvent.value = selectedEvent.value === index ? null : index
}

// AppDataTable이 전달한 원본 인덱스를 사용해 행의 어느 셀을 눌러도 해당 이벤트를 선택합니다.
function selectEventRow(row, _column, _event, rowIndex) {
  const index =
    typeof rowIndex === 'number' && rowIndex >= 0
      ? rowIndex
      : events.value.findIndex((item) => item === row || (item.time === row?.time && item.site === row?.site))
  if (index >= 0) toggleEvent(index)
}

async function selectMapEvent(index) {
  toggleEvent(index)
  if (selectedEvent.value === null) return
  await nextTick()
  if (selectedEvent.value === index) eventsTable.value?.scrollToRow(index)
}

function eventTone(index) {
  if (index === 0) return 'start'
  return index === events.value.length - 1 ? 'end' : 'stop'
}
</script>

<template>
  <div class="vehicle-register vehicle-tracks">
    <p class="overview-intro">차량의 이동 경로와 소독·출입 기록을 연계하여 이동 이력을 확인합니다.</p>

    <div class="vehicle-register__summary vehicle-tracks__summary" aria-label="이동 경로 집계">
      <article v-for="item in summary" :key="item.label" class="vehicle-register__card">
        <!-- 방역 이행 결과가 확인 필요일 때만 배지와 방패에 같은 주의색을 적용합니다. -->
        <span
          class="vehicle-register__mark"
          :class="{ 'vehicle-tracks__mark--pending': item.badge && !track.completed }"
        >
          <component :is="item.icon" aria-hidden="true" />
        </span>
        <div>
          <h2>{{ item.label }}</h2>
          <p v-if="item.badge">
            <span class="vehicle-register__badge" :class="{ 'vehicle-register__badge--pending': !track.completed }">{{
              item.value
            }}</span>
          </p>
          <p v-else>
            <strong>{{ item.value }}</strong> {{ item.unit }}
          </p>
        </div>
      </article>
    </div>

    <div class="vehicle-tracks__main">
      <!-- 차량 선택부터 지도와 이벤트 확인까지 업무 순서대로 키보드 포커스가 이동합니다. -->
      <section class="vehicle-register__card vehicle-tracks__catalog" aria-labelledby="track-vehicles-title">
        <header class="gps-panel__header">
          <h2 id="track-vehicles-title"><List aria-hidden="true" />차량 목록</h2>
          <small v-if="vehicleCount != null">{{ vehicleCount.toLocaleString('ko-KR') }}대</small>
        </header>
        <div class="vehicle-tracks__criteria">
          <div class="vehicle-tracks__search" role="search" aria-label="경로 조회 차량 검색">
            <label class="vehicle-register__plate-search">
              <Search aria-hidden="true" />
              <input v-model.trim="plate" type="search" aria-label="차량번호 검색" placeholder="차량번호 검색" />
            </label>
            <button
              type="button"
              class="vehicle-register__reset vehicle-tracks__filter-button"
              :aria-expanded="showFilters"
              aria-controls="track-search-filters"
              @click="showFilters = !showFilters"
            >
              <SlidersHorizontal aria-hidden="true" />검색 조건
            </button>
          </div>
          <!-- 기간·지역·이행 상태는 현재 선택 차량의 경로에 바로 적용합니다. -->
          <form v-show="showFilters" id="track-search-filters" class="vehicle-tracks__filters" @submit.prevent>
            <label>
              조회 시작
              <input
                v-model="start"
                type="datetime-local"
                aria-label="경로 조회 시작 일시"
                :aria-invalid="invalidRange"
              />
            </label>
            <label>
              조회 종료
              <input
                v-model="end"
                type="datetime-local"
                aria-label="경로 조회 종료 일시"
                :aria-invalid="invalidRange"
              />
            </label>
            <label>
              지역
              <select v-model="region">
                <option value="">전체 지역</option>
                <option v-for="name in provinces" :key="name">{{ name }}</option>
              </select>
            </label>
            <label>
              방역 이행
              <select v-model="biosecurityFilter">
                <option value="">전체</option>
                <option value="complete">이행 완료</option>
                <option value="review">확인 필요</option>
              </select>
            </label>
          </form>
          <InlineFeedback v-if="invalidRange" message="조회 시작은 종료보다 늦을 수 없습니다." />
        </div>
        <div class="vehicle-tracks__table-area" :aria-busy="catalog.pending.value">
          <ApiQueryStatus :pending="catalog.pending.value" :error="catalog.error.value" @retry="catalog.retry" />
          <AppDataTable
            v-if="!catalog.pending.value && !catalog.error.value"
            :data="vehicles"
            row-key="id"
            :current-row-key="vehicleId ?? ''"
            aria-label="이동 경로 조회 차량 목록"
            height="100%"
            empty-text="차량번호와 일치하는 차량이 없습니다."
            :row-class-name="({ row }) => (vehicleId === row.id ? 'is-selected' : '')"
            clickable
            @row-click="selectedVehicle = $event"
          >
            <ElTableColumn label="차량번호" min-width="96">
              <template #default="{ row }">
                <span class="app-data-table__primary">{{ row.plate }}</span>
              </template>
            </ElTableColumn>
            <ElTableColumn label="등록 상태" width="76">
              <template #default="{ row }">
                <span v-if="row.registration === '등록'" class="vehicle-register__badge">{{ row.registration }}</span>
                <span v-else>{{ row.registration }}</span>
              </template>
            </ElTableColumn>
            <ElTableColumn prop="registeredAt" label="등록지역" min-width="90" />
          </AppDataTable>
        </div>
        <AppPagination
          v-model:current-page="page"
          :page-count="pageCount"
          :disabled="catalog.pending.value"
          label="이동 경로 차량 목록 페이지"
          class="vehicle-tracks__pagination"
        />
      </section>
      <section class="vehicle-register__card vehicle-tracks__map-card" aria-labelledby="track-map-title">
        <header class="gps-panel__header">
          <h2 id="track-map-title"><Route aria-hidden="true" />이동 경로 지도</h2>
          <strong v-if="selectedVehicle">{{ selectedVehicle.plate }}</strong>
        </header>
        <div v-if="track" class="vehicle-tracks__map">
          <KakaoMap
            label="차량 이동 경로 지도"
            :path="trackPath"
            :markers="routeMarkers"
            :selected-id="selectedEvent"
            interactive
            @select="selectMapEvent"
          />
          <p v-if="!trackPath.length" class="kakao-map__notice">수집된 GPS 좌표가 없습니다.</p>
        </div>
        <div v-else class="vehicle-tracks__empty">
          <ApiQueryStatus :pending="result.pending.value" :error="result.error.value" @retry="result.retry" />
          <template v-if="!result.pending.value && !result.error.value">
            <MapPin aria-hidden="true" />
            <p role="status">
              {{
                !vehicleId
                  ? target && !awaitingTarget ? '연결된 차량 정보가 없습니다. 차량번호를 다시 확인해 주세요.' : '차량 목록에서 경로를 조회할 차량을 선택하세요.'
                  : invalidRange
                    ? '검색 조건에서 조회 기간을 확인하세요.'
                    : '조회 조건에 맞는 이동 경로가 없습니다.'
              }}
            </p>
          </template>
        </div>
        <div v-if="track" class="vehicle-tracks__legend" aria-label="이동 경로 범례">
          <span class="vehicle-track-tone--start"><MapPin aria-hidden="true" />출발지</span>
          <span class="vehicle-track-tone--end"><MapPin aria-hidden="true" />도착지</span>
          <span v-if="events.length > 2" class="vehicle-track-tone--stop"><i aria-hidden="true"></i>경유지</span>
          <span class="vehicle-track-tone--stop"
            ><i class="vehicle-tracks__legend-line" aria-hidden="true"></i>이동 경로</span
          >
        </div>
      </section>

      <section class="vehicle-register__card vehicle-tracks__events" aria-labelledby="track-events-title">
        <header class="gps-panel__header">
          <h2 id="track-events-title"><List aria-hidden="true" />이동 경로 이벤트 목록</h2>
        </header>
        <div v-if="track" class="vehicle-tracks__table-area">
          <AppDataTable
            ref="eventsTable"
            :data="events"
            :current-row-key="selectedEvent ?? ''"
            aria-label="이동 경로 이벤트 목록"
            empty-text="이동 경로 이벤트가 없습니다."
            :max-height="460"
            :row-class-name="({ rowIndex }) => (selectedEvent === rowIndex ? 'is-selected' : '')"
            clickable
            @row-click="selectEventRow"
          >
            <ElTableColumn label="순서" width="54">
              <template #default="{ $index }">
                <span class="vehicle-tracks__sequence" :class="'vehicle-track-tone--' + eventTone($index)">{{
                  events.length > 1 && $index === 0
                    ? '출발'
                    : events.length > 1 && $index === events.length - 1
                      ? '도착'
                      : $index + 1
                }}</span>
              </template>
            </ElTableColumn>
            <ElTableColumn label="일시" width="88">
              <template #default="{ row }">
                <span class="vehicle-tracks__event-time">{{ dateText(row.time) }}<br />{{ timeText(row.time) }}</span>
              </template>
            </ElTableColumn>
            <ElTableColumn label="시설명" min-width="150">
              <template #default="{ row }">
                <span class="app-data-table__primary">{{ row.site || '—' }}</span>
              </template>
            </ElTableColumn>
            <ElTableColumn label="방역 연계" width="74">
              <template #default="{ row }">
                <span
                  v-if="row.linked !== null"
                  class="vehicle-register__badge"
                  :class="{ 'vehicle-register__badge--pending': !row.linked }"
                  >{{ row.linked ? '확인' : '확인 중' }}</span><span v-else>–</span>
              </template>
            </ElTableColumn>
          </AppDataTable>
        </div>
        <p v-if="track" class="vehicle-tracks__notice" :class="{ 'vehicle-tracks__notice--pending': !track.completed }">
          <component :is="track.completed ? CircleCheck : TriangleAlert" aria-hidden="true" />
          {{
            !demoMode
              ? result.data.value.summary.statusMessage
              : track.completed
                ? '소독·출입 기록이 정상적으로 연계되었으며, 방역 이행이 완료되었습니다.'
                : '일부 소독·출입 기록의 방역 연계 상태를 확인해야 합니다.'
          }}
        </p>
        <p v-else class="vehicle-tracks__empty">조회한 경로의 출입·소독 이벤트가 여기에 표시됩니다.</p>
      </section>
    </div>
  </div>
</template>
