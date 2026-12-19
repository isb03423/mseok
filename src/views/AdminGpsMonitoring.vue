<!-- 관리자 실시간 GPS 관제 -->

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  ChartNoAxesColumn,
  CirclePause,
  Clock,
  Gauge,
  List,
  MapPin,
  Maximize,
  Minimize,
  Radio,
  Satellite,
  Search,
  ShieldCheck,
  SlidersHorizontal,
  TriangleAlert,
  Truck,
  WifiOff,
} from 'lucide-vue-next'
import { ElTableColumn } from 'element-plus'
import { GPS_STATES, GPS_SUMMARY, GPS_VEHICLES } from '../api/adminGpsDemo.js'
import { isDemoMode } from '../api/client.js'
import { displayDateTime, getData, timePart, vehicleTypes } from '../api/operations.js'
import { openSseStream } from '../api/sse.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import ApiQueryStatus from '../components/ApiQueryStatus.vue'
import AppDataTable from '../components/AppDataTable.vue'
import AppPagination from '../components/AppPagination.vue'
import { dailyChange } from '../utils/dailyChange.js'
import { lookupMapAddress, mapCoordinate } from '../utils/kakaoMaps.js'
import KakaoMap from '../components/KakaoMap.vue'

const demoMode = isDemoMode()
const icons = {
  pin: MapPin,
  offline: WifiOff,
  truck: Truck,
  pause: CirclePause,
  alert: TriangleAlert,
}
const stateKeys = Object.keys(GPS_STATES)
const activeStates = ref([...stateKeys])

// 개별 필터와 같은 상태를 읽고 바꿔 지도와 차량 목록에 바로 반영합니다.
const allStatesSelected = computed({
  get: () => activeStates.value.length === stateKeys.length,
  set: (checked) => {
    activeStates.value = checked ? [...stateKeys] : []
  },
})
const query = ref('')
const listState = ref('')
const filtersOpen = ref(false)
const page = ref(1)
// 차량 상태 필터를 열었을 때 카드 전체 높이가 커지지 않도록 표시 행 수를 8건으로 줄입니다.
const pageSize = computed(() => (filtersOpen.value ? 8 : 10))
watch(pageSize, (next, prev) => {
  page.value = Math.floor(((page.value - 1) * prev) / next) + 1
}, { flush: 'sync' })
const selectedId = ref(demoMode ? GPS_VEHICLES[0].id : '')
const enlarged = ref(false)
const mapToggle = ref(null)
const gpsCodes = { moving: 'DRIVING', parked: 'STOPPED', alert: 'SUSPECTED', offline: 'NO_SIGNAL' }
const gpsStatus = Object.fromEntries(Object.entries(gpsCodes).map(([key, code]) => [code, key]))
const filteredStates = computed(() =>
  activeStates.value.filter((state) => !listState.value || listState.value === state),
)
// 차량 목록과 지도 좌표는 같은 조회 결과를 사용하고, 선택 차량 상세는 별도로 조회합니다.
const listing = useApiQuery(() => !demoMode && ({
  page: page.value - 1, size: pageSize.value, plateNumber: query.value,
  statuses: filteredStates.value.map((state) => gpsCodes[state]).join(','),
}), (params, signal) => getData('/admin/gps/realtime', params, signal))
const summary = computed(() => {
  if (demoMode) return GPS_SUMMARY
  const data = listing.data.value?.kpi
  // 로딩 중에도 상단 KPI 카드 레이아웃이 밀리지 않도록 기본 뼈대를 유지합니다.
  if (!data) return GPS_SUMMARY.map((item) => ({ ...item, value: '—', rate: '', delta: '전일 대비 —' }))
  const keys = ['receivingCount', 'noSignalCount', 'drivingCount', 'stoppedCount', 'suspectedCount']
  const rates = [data.receivingRate, data.noSignalRate]
  return GPS_SUMMARY.map((item, index) => ({
    ...item,
    value: data[keys[index]].toLocaleString('ko-KR'),
    rate: index < 2 ? rates[index].toFixed(1) + '%' : '',
    delta: dailyChange(data[keys[index]], data.diffs?.[keys[index]], '대'),
  }))
})

// 지도 체크박스, 목록 필터, 차량번호 검색이 같은 목록을 거릅니다. 지도에는 페이지에 관계없이 일치 차량을 표시합니다.
const matchingVehicles = computed(() =>
  GPS_VEHICLES.filter(
    (vehicle) =>
      activeStates.value.includes(vehicle.status) &&
      (!listState.value || vehicle.status === listState.value) &&
      vehicle.plate.replace(/\s/g, '').includes(query.value.replace(/\s/g, '')),
  ),
)
// 지도는 서버의 전체 마커를 받습니다. 현재 페이지 밖 마커를 선택해도 차량 상세를 열 수 있습니다.
const mapVehicles = computed(() => {
  if (demoMode) return matchingVehicles.value
  if (!filteredStates.value.length) return []
  return listing.data.value?.mapMarkers.flatMap((item) => {
    const point = mapCoordinate(item)
    const status = gpsStatus[item.status]
    return point && filteredStates.value.includes(status) ? [{
      ...point, id: item.vehicleId, plate: item.plateNumber, status,
    }] : []
  }) ?? []
})
const mapCounts = computed(() => {
  const data = listing.data.value?.kpi
  if (!data) return {}
  return { all: data.receivingCount + data.noSignalCount, moving: data.drivingCount,
    parked: data.stoppedCount, alert: data.suspectedCount, offline: data.noSignalCount }
})
const countText = (count) => count == null ? '—' : count.toLocaleString('ko-KR') + '대'
const totalPages = computed(() => Math.max(1, demoMode ? Math.ceil(matchingVehicles.value.length / pageSize.value) : listing.data.value?.pageInfo.totalPages ?? 1))
const pageVehicles = computed(() =>
  demoMode ? matchingVehicles.value.slice((page.value - 1) * pageSize.value, page.value * pageSize.value)
    : (!filteredStates.value.length ? [] : listing.data.value?.items.map((item) => ({
      id: item.vehicleId, plate: item.plateNumber, status: gpsStatus[item.status] ?? 'offline',
      region: item.region, latitude: item.latitude, longitude: item.longitude,
      routeFrom: item.routeFrom, routeTo: item.routeTo,
    })) ?? []),
)
// 새 GPS 수신으로 목록 순서가 바뀌어도 보고 있던 차량이 결과에 있으면 상세 선택을 유지합니다.
const selectedRow = computed((previous) => {
  const id = selectedId.value || previous?.id
  return pageVehicles.value.find((item) => item.id === id) ??
    mapVehicles.value.find((item) => item.id === id) ?? pageVehicles.value[0]
})
const detail = useApiQuery(() => !demoMode && selectedRow.value?.id, (id, signal) =>
  getData('/admin/gps/realtime/' + id, { hours: 3 }, signal))

// GPS 저장 알림이 오면 지도와 목록을 갱신합니다. 재연결 시에는 끊긴 동안의 변경을 현재 조회로 따라잡습니다.
const streamState = ref(demoMode ? 'demo' : 'connecting')
const streamStates = {
  demo: { label: '시연 모드', tone: 'offline' },
  connecting: { label: '연결 중', tone: 'offline' },
  connected: { label: '연결됨', tone: 'moving' },
  reconnecting: { label: '다시 연결 중', tone: 'parked' },
  authError: { label: '인증 필요', tone: 'alert' },
}
const streamStatus = computed(() => streamStates[streamState.value])
let gpsStream
onMounted(() => {
  if (demoMode) return
  gpsStream = openSseStream('/admin/gps/realtime/stream', {
    onEvent({ event, data }) {
      if (event === 'connected') {
        streamState.value = 'connected'
        listing.refresh()
        detail.refresh()
      } else if (event === 'gps-updated') {
        const { vehicleId } = JSON.parse(data)
        listing.refresh()
        if (vehicleId === selectedRow.value?.id) detail.refresh()
      }
    },
    onError: () => { streamState.value = 'reconnecting' },
    onAuthError: () => { streamState.value = 'authError' },
  })
})
// 다른 메뉴로 이동하면 이 화면이 해제되므로 스트림과 예약된 재연결도 함께 닫습니다.
onBeforeUnmount(() => gpsStream?.close())
// 장비가 속도를 보내지 않은 측정점은 그래프와 평균에서 제외합니다. 실제 정차 속도 0은 표시합니다.
const speedPoints = computed(() => detail.data.value?.speedTrend.filter(({ speedKmh }) => speedKmh != null) ?? [])
const selected = computed(() => {
  if (demoMode) return matchingVehicles.value.find((vehicle) => vehicle.id === selectedId.value)
  const result = detail.data.value
  if (!result || result.vehicleId !== selectedRow.value?.id) return null
  return {
    ...selectedRow.value, status: gpsStatus[result.drivingStatus] ?? selectedRow.value.status,
    speed: result.currentSpeedKmh, receivedAt: displayDateTime(result.lastReceivedAt),
    purpose: vehicleTypes[result.vehicleType] ?? result.vehicleType ?? '—',
    region: result.ownerRegion, latitude: result.latitude, longitude: result.longitude,
    disinfectionSite: result.latestDisinfection?.facilityName, entrySite: result.latestEntry?.facilityName,
    certificate: result.certificateNo, speeds: speedPoints.value.map((point) => point.speedKmh),
    routeFrom: result.routeFrom, routeTo: result.routeTo, startedAt: displayDateTime(result.startedAt),
  }
})
// 선택한 차량의 최신 좌표만 주소로 변환합니다. 차량을 바꾸면 이전 좌표의 응답을 무시합니다.
const selectedPoint = computed(() => mapCoordinate(selected.value))
const locationAddress = ref(null)
watch([() => selectedPoint.value?.latitude, () => selectedPoint.value?.longitude], async ([latitude, longitude], _, onCleanup) => {
  locationAddress.value = null
  if (latitude == null || longitude == null) return
  let active = true
  onCleanup(() => { active = false })
  try {
    const address = await lookupMapAddress({ latitude, longitude })
    if (active) locationAddress.value = address
  } catch {
    // 지도 서비스 오류가 발생해도 아래에서 원본 좌표를 표시합니다.
  }
}, { immediate: true })
const positionText = computed(() => {
  const point = selectedPoint.value
  return locationAddress.value ?? (point ? `${point.latitude}, ${point.longitude}` : '기록 없음')
})
const speedLabels = computed(() => {
  const labels = demoMode ? ['11:30', '12:00', '12:30', '13:00', '13:30', '14:00', '14:30']
    : speedPoints.value.map((point) => timePart(point.recordedAt))
  if (labels.length === 1) return [{ label: labels[0], x: 191 }]
  const count = Math.min(labels.length, 7)
  return Array.from({ length: count }, (_, index) => {
    const pointIndex = Math.round(index * (labels.length - 1) / (count - 1))
    return { label: labels[pointIndex], x: 40 + pointIndex * 302 / (labels.length - 1) }
  })
})

// 필터가 바뀌면 선택 차량이 있는 페이지를 엽니다. 선택이 사라졌다면 첫 번째 결과를 표시합니다.
watch(matchingVehicles, (vehicles) => {
  if (!demoMode) return
  const selectionIndex = vehicles.findIndex((vehicle) => vehicle.id === selectedId.value)
  if (selectionIndex < 0) selectedId.value = vehicles[0]?.id ?? ''
  page.value = selectionIndex > 0 ? Math.floor(selectionIndex / pageSize.value) + 1 : 1
})
watch([query, filteredStates], () => {
  if (!demoMode) {
    page.value = 1
    selectedId.value = ''
  }
})

function openVehicle(id) {
  selectedId.value = id
  if (!demoMode) return
  const index = matchingVehicles.value.findIndex((vehicle) => vehicle.id === id)
  page.value = Math.floor(index / pageSize.value) + 1
}

async function toggleEnlarged() {
  enlarged.value = !enlarged.value
  await nextTick()
  mapToggle.value?.focus()
}

function handleMapEscape(event) {
  if (!enlarged.value) return
  event.stopPropagation()
  toggleEnlarged()
}

// 최고 속도가 100km/h를 넘을 때도 그래프 상단에 잘리지 않도록 20km/h 단위로 눈금 상한을 계산합니다.
const speedScaleMax = computed(() => {
  const peak = Math.max(0, ...(selected.value?.speeds ?? []))
  return Math.max(100, Math.ceil(peak / 20) * 20)
})
const speedTicks = computed(() => {
  const step = speedScaleMax.value / 5
  return [5, 4, 3, 2, 1, 0].map((level) => Math.round(step * level))
})

// 선택 차량의 속도를 SVG 플롯 영역(x: 40~342, y: 22~142) 좌표로 변환해 추이 선과 채움 영역을 그립니다.
const speedCoordinates = computed(() => {
  const speeds = selected.value?.speeds ?? []
  if (speeds.length === 1) {
    return [[191, 142 - (speeds[0] / speedScaleMax.value) * 120]]
  }
  return speeds.map((speed, index) => [
    40 + (index * 302) / Math.max(1, speeds.length - 1),
    142 - (speed / speedScaleMax.value) * 120,
  ])
})
const speedLine = computed(() => speedCoordinates.value.map(([x, y]) => `${x},${y}`).join(' '))
const speedArea = computed(() => `40,142 ${speedLine.value} 342,142`)
const latestSpeedPoint = computed(() => speedCoordinates.value.at(-1) ?? null)

// 최근 3시간 속도 이력의 평균·최고 속도를 계산해 차트 상단 요약으로 표시합니다.
const speedSummary = computed(() => {
  const speeds = selected.value?.speeds ?? []
  if (!speeds.length) return null
  const peak = Math.round(Math.max(...speeds))
  const average = Math.round(speeds.reduce((sum, value) => sum + value, 0) / speeds.length)
  return { average, peak }
})

// 관제 마커의 색과 설명에 목록과 같은 GPS 상태를 사용합니다.
const gpsTones = { moving: 'blue', parked: 'green', alert: 'red', offline: 'gray' }
const vehicleMarkers = computed(() => mapVehicles.value.map((vehicle) => ({
  ...vehicle,
  label: '지도 차량 ' + vehicle.plate,
  title: vehicle.plate + ' · ' + GPS_STATES[vehicle.status].label,
  tone: gpsTones[vehicle.status],
})))
</script>

<template>
  <div class="vehicle-register gps-monitor">
    <p class="overview-intro">이동경로를 사전 등록한 차량의 실시간 위치와 운행 상태를 모니터링합니다.</p>
    <ApiQueryStatus :pending="listing.pending.value" :error="listing.error.value" @retry="listing.retry" />
    <div class="vehicle-register__summary gps-monitor__summary" aria-label="GPS 관제 현황">
      <article
        v-for="item in summary"
        :key="item.title"
        class="vehicle-register__card"
        :class="{
          'vehicle-register__summary--alert': item.icon === 'alert',
          'vehicle-register__summary--gps': ['pause', 'offline'].includes(item.icon),
        }"
      >
        <span class="vehicle-register__mark"
          ><component :is="icons[item.icon]" aria-hidden="true"
        /></span>
        <div>
          <h2>{{ item.title }}</h2>
          <p>
            <strong>{{ item.value }}</strong> 대 <small v-if="item.rate">({{ item.rate }})</small>
          </p>
          <p class="gps-monitor__delta">{{ item.delta }}</p>
        </div>
      </article>
    </div>

    <div class="gps-monitor__body">
      <!-- 크게 보기는 같은 지도의 컨테이너를 넓혀 선택 상태를 유지합니다. -->
      <section
        class="vehicle-register__card gps-monitor__map"
        :class="{ 'gps-monitor__map--enlarged': enlarged }"
        @keydown.esc="handleMapEscape"
      >
        <header class="gps-panel__header">
          <h2><Satellite aria-hidden="true" /> 전국 실시간 차량 위치</h2>
          <div class="gps-map__header-actions">
            <!-- 장비 수신 여부와 혼동하지 않도록 브라우저의 SSE 연결 상태를 별도로 표시합니다. -->
            <span class="gps-status gps-stream-status" :class="'gps-state--' + streamStatus.tone" role="status">
              <span class="gps-status__dot" aria-hidden="true"></span>
              {{ demoMode ? streamStatus.label : 'SSE ' + streamStatus.label }}
            </span>
            <button
              ref="mapToggle"
              class="gps-panel__button"
              type="button"
              :aria-label="enlarged ? '확대 지도 닫기' : '지도 크게 보기'"
              :aria-expanded="enlarged"
              @click="toggleEnlarged"
            >
              <component :is="enlarged ? Minimize : Maximize" aria-hidden="true" />
            </button>
          </div>
        </header>
        <!-- 체크박스의 전체·부분 선택은 그대로 쓰고, 표시에는 지도 범례의 상태색을 사용합니다. -->
        <div class="gps-map__filters" role="group" aria-label="지도 차량 상태">
          <label>
            <input
              v-model="allStatesSelected"
              :indeterminate.prop="activeStates.length > 0 && !allStatesSelected"
              type="checkbox"
            />
            <span class="gps-map__filter-chip">
              <span class="gps-map__filter-indicator" aria-hidden="true"></span>
              전체
            </span>
          </label>
          <label v-for="(state, key) in GPS_STATES" :key="key" :class="'gps-state--' + key">
            <input v-model="activeStates" type="checkbox" :value="key" />
            <span class="gps-map__filter-chip">
              <span class="gps-map__filter-indicator" aria-hidden="true"></span>
              {{ state.label }}
            </span>
          </label>
        </div>
        <div class="gps-map">
          <KakaoMap
            label="실시간 차량 위치 지도"
            :markers="vehicleMarkers"
            :selected-id="selectedId"
            interactive
            @select="openVehicle"
          />
          <p v-if="!mapVehicles.length && !listing.pending.value" class="kakao-map__notice">
            표시할 차량 위치가 없습니다.
          </p>
          <dl class="gps-map__legend">
            <div>
              <dt>전체</dt>
              <dd>{{ demoMode ? '86,247대' : countText(mapCounts.all) }}</dd>
            </div>
            <div v-for="(state, key) in GPS_STATES" :key="key" :class="'gps-state--' + key">
              <dt><span aria-hidden="true"></span>{{ state.label }}</dt>
              <dd>{{ demoMode ? state.count + '대' : countText(mapCounts[key]) }}</dd>
            </div>
          </dl>
        </div>
      </section>

      <section class="vehicle-register__card gps-monitor__list" aria-labelledby="gps-list-title">
        <header class="gps-panel__header">
          <h2 id="gps-list-title" tabindex="-1">
            <List aria-hidden="true" /> 운행 등록 차량 <small>(전체 {{ demoMode ? '86,247대' : countText(mapCounts.all) }})</small>
          </h2>
        </header>
        <div class="gps-list__search">
          <label class="vehicle-register__plate-search">
            <Search aria-hidden="true" /><input
              v-model.trim="query"
              type="search"
              aria-label="관제 차량번호 검색"
              placeholder="차량번호 검색"
            />
          </label>
          <button
            class="gps-panel__button"
            type="button"
            aria-label="차량 목록 필터"
            :aria-expanded="filtersOpen"
            aria-controls="gps-list-status"
            @click="filtersOpen = !filtersOpen"
          >
            <SlidersHorizontal aria-hidden="true" />
          </button>
        </div>
        <label v-show="filtersOpen" id="gps-list-status" class="gps-list__filter"
          >차량 상태
          <select v-model="listState">
            <option value="">전체</option>
            <option v-for="(state, key) in GPS_STATES" :key="key" :value="key">
              {{ state.label }}
            </option>
          </select>
        </label>
        <div class="vehicle-register__table gps-list__table">
          <AppDataTable
            :data="pageVehicles"
            row-key="id"
            :current-row-key="selectedId"
            aria-label="GPS 관제 차량 목록"
            empty-text="검색 결과가 없습니다."
            :row-class-name="({ row }) => (selectedId === row.id ? 'vehicle-register__selected is-selected' : '')"
            clickable
            @row-click="(row) => openVehicle(row.id)"
          >
            <ElTableColumn label="차량번호" min-width="105">
              <template #default="{ row }">
                <span class="app-data-table__primary">{{ row.plate }}</span>
              </template>
            </ElTableColumn>
            <ElTableColumn label="상태" width="106">
              <template #default="{ row }">
                <span class="gps-status" :class="'gps-state--' + row.status">{{
                  GPS_STATES[row.status].label
                }}</span>
              </template>
            </ElTableColumn>
            <ElTableColumn prop="region" :label="demoMode ? '현재 위치(시·군)' : '등록 지역'" min-width="115" />
          </AppDataTable>
        </div>
        <AppPagination
          v-model:current-page="page"
          :page-count="totalPages"
          :disabled="listing.pending.value"
          label="관제 차량 목록 페이지"
        />
      </section>

      <!-- 상세와 그래프는 같은 선택 차량을 참조하므로 지도나 표 어디에서 선택해도 함께 갱신됩니다. -->
      <section
        class="vehicle-register__card gps-monitor__detail"
        aria-labelledby="gps-detail-title"
      >
        <header class="gps-panel__header">
          <h2 id="gps-detail-title"><Truck aria-hidden="true" /> 선택 차량 상세정보</h2>
        </header>
        <ApiQueryStatus :pending="detail.pending.value" :error="detail.error.value" @retry="detail.retry" />
        <div v-if="selected" class="gps-detail__content" :class="'gps-state--' + selected.status">
          <!-- 상단 영역에 차량번호·운행 상태·최종 수신 시각과 핵심 실시간 지표(현재 속도·GPS 상태)를 모읍니다. -->
          <div class="gps-detail__hero">
            <div class="gps-detail__identity">
              <div class="gps-detail__plate-group">
                <strong class="gps-detail__plate">{{ selected.plate }}</strong>
                <span class="gps-status gps-status--detail" :class="'gps-state--' + selected.status">
                  <span class="gps-status__dot" aria-hidden="true"></span>
                  {{ GPS_STATES[selected.status].label }}
                </span>
              </div>
              <div class="gps-detail__received">
                <span class="gps-detail__received-label"><Clock aria-hidden="true" /> 최종 수신</span>
                <time>{{ selected.receivedAt || '기록 없음' }}</time>
              </div>
            </div>

            <dl class="gps-detail__telemetry">
              <div class="gps-detail__metric">
                <dt><Gauge aria-hidden="true" /> 현재 속도</dt>
                <dd :class="{ 'gps-detail__value--muted': selected.speed === null }">
                  {{ selected.speed === null ? '기록 없음' : selected.speed + ' km/h' }}
                </dd>
              </div>
              <div class="gps-detail__metric">
                <dt>
                  <component :is="selected.status === 'offline' ? WifiOff : Radio" aria-hidden="true" />
                  GPS 상태
                </dt>
                <dd
                  class="gps-detail__signal"
                  :class="
                    selected.status === 'offline' ? 'gps-detail__signal--offline' : 'gps-detail__signal--online'
                  "
                >
                  <span class="gps-detail__signal-dot" aria-hidden="true"></span>
                  {{ selected.status === 'offline' ? '미수신' : '정상 수신' }}
                </dd>
              </div>
            </dl>
          </div>

          <!-- 차량 기본 제원, 현재 위치, 최근 소독·출입 이력을 의미 단위로 묶어 한눈에 비교할 수 있게 합니다. -->
          <div class="gps-detail__sections">
            <dl class="gps-detail__history">
              <div><dt>등록 출발지</dt><dd>{{ selected.routeFrom || '기록 없음' }}</dd></div>
              <div><dt>등록 목적지</dt><dd>{{ selected.routeTo || '기록 없음' }}</dd></div>
              <div><dt>관제 시작</dt><dd>{{ selected.startedAt || '기록 없음' }}</dd></div>
            </dl>
            <dl class="gps-detail__specs">
              <div>
                <dt>차량 용도</dt>
                <dd>{{ selected.purpose }}</dd>
              </div>
              <div>
                <dt>소유 지역</dt>
                <dd :class="{ 'gps-detail__value--muted': !selected.region }">
                  {{ selected.region || '기록 없음' }}
                </dd>
              </div>
            </dl>

            <dl class="gps-detail__location">
              <div>
                <dt><MapPin aria-hidden="true" /> 현재 위치</dt>
                <dd>
                  <span v-if="selected.status === 'offline'" class="gps-detail__location-tag">마지막 위치</span>
                  <span>{{ positionText }}</span>
                </dd>
              </div>
            </dl>

            <dl class="gps-detail__history">
              <div>
                <dt>최근 소독시설</dt>
                <dd :class="{ 'gps-detail__value--muted': !selected.disinfectionSite }">
                  {{ selected.disinfectionSite || '기록 없음' }}
                </dd>
              </div>
              <div>
                <dt>최근 출입시설</dt>
                <dd :class="{ 'gps-detail__value--muted': !selected.entrySite }">
                  {{ selected.entrySite || '기록 없음' }}
                </dd>
              </div>
              <div>
                <dt>소독 이력</dt>
                <dd v-if="selected.certificate" class="gps-detail__certificate">
                  <span class="gps-detail__cert-badge">
                    <ShieldCheck aria-hidden="true" /> 소독 완료
                  </span>
                  <span class="gps-detail__cert-no">필증번호: {{ selected.certificate }}</span>
                </dd>
                <dd v-else class="gps-detail__value--muted">기록 없음</dd>
              </div>
            </dl>
          </div>

          <!-- 하단 차트 영역은 카드의 남은 높이를 채워 데이터 유무와 관계없이 균형 있는 배치를 유지합니다. -->
          <div class="gps-detail__chart">
            <div class="gps-detail__chart-head">
              <h3><ChartNoAxesColumn aria-hidden="true" /> 최근 3시간 이동 현황</h3>
              <div v-if="speedSummary" class="gps-detail__chart-stats">
                <span>평균 <strong>{{ speedSummary.average }}</strong></span>
                <span>최고 <strong>{{ speedSummary.peak }} km/h</strong></span>
              </div>
            </div>
            <svg
              v-if="speedCoordinates.length"
              viewBox="0 0 360 176"
              role="img"
              :aria-label="selected.plate + ' 최근 3시간 속도 추이'"
            >
              <defs>
                <linearGradient id="gps-speed-area-gradient" x1="0" y1="0" x2="0" y2="1">
                  <stop offset="0%" class="gps-chart__stop-top" />
                  <stop offset="100%" class="gps-chart__stop-bottom" />
                </linearGradient>
              </defs>
              <path
                class="gps-chart__grid"
                d="M40 22h302M40 46h302M40 70h302M40 94h302M40 118h302"
              />
              <path class="gps-chart__axis" d="M40 22v120h302" />
              <polygon v-if="speedCoordinates.length > 1" class="gps-chart__area" :points="speedArea" />
              <polyline class="gps-chart__line" :points="speedLine" />
              <g v-if="latestSpeedPoint" class="gps-chart__point">
                <circle class="gps-chart__point-halo" :cx="latestSpeedPoint[0]" :cy="latestSpeedPoint[1]" r="6" />
                <circle class="gps-chart__point-core" :cx="latestSpeedPoint[0]" :cy="latestSpeedPoint[1]" r="3" />
              </g>
              <g class="gps-chart__labels">
                <text x="8" y="13">km/h</text>
                <text
                  v-for="(tick, index) in speedTicks"
                  :key="tick"
                  x="33"
                  :y="26 + 24 * index"
                  text-anchor="end"
                >
                  {{ tick }}
                </text>
                <text
                  v-for="({ label, x }, index) in speedLabels"
                  :key="index"
                  :x="x"
                  y="160"
                  text-anchor="middle"
                >
                  {{ label }}
                </text>
              </g>
            </svg>
            <div v-else class="gps-detail__chart-empty">
              <span class="gps-detail__empty-icon" aria-hidden="true">
                <component :is="selected.status === 'offline' ? WifiOff : ChartNoAxesColumn" />
              </span>
              <p class="gps-detail__empty-title">수신된 속도 데이터가 없습니다.</p>
              <p class="gps-detail__empty-desc">
                {{
                  selected.status === 'offline'
                    ? 'GPS 신호가 복구되면 최근 3시간 이동 속도가 표시됩니다.'
                    : '최근 3시간 내 기록된 주행 속도 이력이 없습니다.'
                }}
              </p>
            </div>
          </div>
        </div>
        <div v-else-if="!detail.pending.value && !detail.error.value" class="gps-detail__empty">
          <span class="gps-detail__empty-icon" aria-hidden="true"><Truck /></span>
          <p class="gps-detail__empty-title">표시할 차량이 없습니다.</p>
          <p class="gps-detail__empty-desc">이동경로를 등록한 차량이 목록과 지도에 표시됩니다.</p>
        </div>
      </section>
    </div>
  </div>
</template>
