<!-- 관리자의 차량 이동 경로 조회 화면 -->

<script setup>
import { computed, nextTick, reactive, ref, watch } from 'vue'
import {
  CarFront,
  CircleCheck,
  Clock3,
  List,
  MapPin,
  Route,
  ShieldCheck,
  TriangleAlert,
  Warehouse,
} from 'lucide-vue-next'
import { ElTableColumn } from 'element-plus'
import { loadDemoPlateCorrection } from '../api/hubPlateDemo.js'
import { DEMO_VEHICLE_TRACKS } from '../api/adminVehicleTrackDemo.js'
import { PROVINCES, regionSearchNames } from '../constants/koreanDistricts.js'
import { isDemoMode } from '../api/client.js'
import { getData, kstDateTime, loadVehicles, vehicleStatusLabels } from '../api/operations.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import ApiQueryStatus from '../components/ApiQueryStatus.vue'
import AppDataTable from '../components/AppDataTable.vue'
import AppPagination from '../components/AppPagination.vue'
import KakaoMap from '../components/KakaoMap.vue'
import {
  coordinateKey,
  formatCoordinateText,
  getCachedAddress,
  mapCoordinate,
  resolveCoordinateAddress,
} from '../utils/kakaoMaps.js'
import InlineFeedback from '../components/InlineFeedback.vue';

const props = defineProps({ initialTarget: { type: Object, default: null } })
const demoMode = isDemoMode()
const target = props.initialTarget
const defaults = {
  start: '',
  end: '',
  region: '',
  plate: '',
}
// 탐지에서 진입하면 탐지 발생일의 전체 KST 구간과 연결 차량을 먼저 적용합니다.
const initialFilters = {
  start: target?.date ? `${target.date}T00:00` : defaults.start,
  end: target?.date ? `${target.date}T23:59` : defaults.end,
  region: '',
  plate: target?.plate && target.plate !== '—' ? target.plate : '',
}
// draft에는 입력 중인 조건, filters에는 조회 버튼으로 확정한 조건을 보관합니다.
const draft = reactive({ ...initialFilters })
const filters = ref({ ...initialFilters })
const error = ref('')
const pinnedVehicle = ref(target?.id != null ? { id: target.id, plate: target.plate } : null)
const selectedVehicle = ref(null)
const page = ref(1)
const pageSize = 13
const selectedEvent = ref(null)
const eventsTable = ref(null)
const provinces = PROVINCES
const plateKey = (value) => value.replace(/\s/g, '').toUpperCase()

const catalog = useApiQuery(() => !demoMode && ({
  page: page.value - 1, size: pageSize, plateNumber: filters.value.plate, gpsEquipped: true,
}), loadVehicles)
const demoMatches = computed(() => DEMO_VEHICLE_TRACKS.map((item) =>
  item.id === 'track-hongseong' ? { ...item, plate: loadDemoPlateCorrection() || item.plate } : item,
).filter((item) => plateKey(item.plate).includes(plateKey(filters.value.plate))))
// 차량 목록에는 등록 상태를 표시하고 지역 조건은 선택 차량의 경로 조회에서 사용합니다.
const vehicles = computed(() => demoMode
  ? demoMatches.value.slice((page.value - 1) * pageSize, page.value * pageSize)
  : catalog.data.value?.items.map((item) => ({
    id: item.vehicleId, plate: item.plateNumber,
    registration: vehicleStatusLabels[item.status] ?? '—',
  })) ?? [])
const awaitingTarget = ref(Boolean(target && target.id == null && initialFilters.plate))
watch([vehicles, () => catalog.pending.value], ([items, pending]) => {
  if (!awaitingTarget.value || pending || catalog.error.value) return
  const matches = items.filter((item) => plateKey(item.plate) === plateKey(target.plate))
  if (matches.length === 1) selectedVehicle.value = matches[0]
  awaitingTarget.value = false
}, { immediate: true })
// 목록에 차량이 있으면 수동 선택이 없을 때 맨 위 차량을 자동으로 선택합니다.
const activeVehicle = computed(() => {
  if (selectedVehicle.value && vehicles.value.some((item) => item.id === selectedVehicle.value.id)) {
    return selectedVehicle.value
  }
  if (pinnedVehicle.value) return pinnedVehicle.value
  if (awaitingTarget.value) return null
  return vehicles.value[0] ?? null
})
const vehicleId = computed(() => activeVehicle.value?.id)
const result = useApiQuery(() => !demoMode && vehicleId.value && ({
  id: vehicleId.value, from: filters.value.start && filters.value.start + ':00+09:00',
  to: filters.value.end && filters.value.end + ':59.999999+09:00', region: regionSearchNames(filters.value.region),
}), ({ id, ...params }, signal) => getData('/admin/vehicles/' + id + '/gps-tracks', params, signal))
// 새 페이지를 불러오는 동안 직전 페이지 수를 유지해 페이지 버튼이 사라지지 않게 합니다.
const pageInfo = computed((previous) => catalog.data.value?.pageInfo ?? previous)
const vehicleCount = computed(() => demoMode ? demoMatches.value.length : catalog.data.value?.pageInfo?.totalElements)
const pageCount = computed(() => Math.max(1, demoMode ? Math.ceil(demoMatches.value.length / pageSize) : pageInfo.value?.totalPages ?? 1))

// 백엔드 응답의 trips(운행별 최초·종료 직전 GPS)를 우선 사용하고,
// trips 필드가 없거나 비어 있는 순수 GPS 경로는 coordinates의 최초 좌표로 시작 위치를 보완합니다.
function resolveTripGpsList(data) {
  if (Array.isArray(data.trips) && data.trips.length) return data.trips
  const coordinates = (data.coordinates ?? []).filter((point) => point?.gpsRecorded === true)
  const byPlan = new Map()
  for (const point of coordinates) {
    if (point?.planId == null || !point.recordedAt || point.latitude == null || point.longitude == null) continue
    if (!byPlan.has(point.planId)) {
      byPlan.set(point.planId, {
        planId: point.planId,
        startedAt: point.recordedAt,
        startLatitude: point.latitude,
        startLongitude: point.longitude,
        endedAt: null,
        endLatitude: null,
        endLongitude: null,
      })
    }
  }
  if (byPlan.size) {
    if (!Array.isArray(data.trips) || !(data.events?.length)) return [...byPlan.values()]
    return []
  }
  if (!(data.events?.length) && coordinates.length && coordinates[0]?.recordedAt
    && coordinates[0].latitude != null && coordinates[0].longitude != null) {
    return [{
      planId: 'gps',
      startedAt: coordinates[0].recordedAt,
      startLatitude: coordinates[0].latitude,
      startLongitude: coordinates[0].longitude,
      endedAt: null,
      endLatitude: null,
      endLongitude: null,
    }]
  }
  return []
}

const track = computed(() => {
  if (!demoMode) {
    const data = result.data.value
    if (!data || (!data.coordinates.length && !data.events.length && !(data.trips?.length))) return null
    const facilityEvents = (data.events ?? []).map((item) => ({
      id: `event-${item.seq}`, time: kstDateTime(item.occurredAt),
      planId: item.planId,
      sortTime: Date.parse(item.occurredAt), sortOrder: 1,
      type: item.eventType || '시설 방문',
      facilityType: item.facilityType,
      site: item.facilityName, linked: item.biosecurityLinked,
      latitude: item.latitude, longitude: item.longitude,
      isGpsPoint: false,
    }))
    // 거점 자동 시작 위치 또는 최초 GPS와 종료 직전 GPS를 시작·종료 항목으로 합칩니다.
    const trips = resolveTripGpsList(data)
    const tripOrder = new Map(trips.map((trip, index) => [trip.planId, index]))
    const gpsEvents = trips.flatMap((trip) => {
      const items = []
      if (trip.startedAt && trip.startLatitude != null && trip.startLongitude != null) {
        items.push({
          id: `trip-start-${trip.planId}`, time: kstDateTime(trip.startedAt),
          planId: trip.planId,
          sortTime: Date.parse(trip.startedAt), sortOrder: 0,
          type: 'GPS_START', facilityType: null, site: trip.startFacilityName ?? '', linked: null,
          latitude: trip.startLatitude, longitude: trip.startLongitude,
          isGpsPoint: !trip.startFacilityName,
        })
      }
      if (trip.endedAt && trip.endLatitude != null && trip.endLongitude != null) {
        items.push({
          id: `trip-end-${trip.planId}`, time: kstDateTime(trip.endedAt),
          planId: trip.planId,
          sortTime: Date.parse(trip.endedAt), sortOrder: 2,
          type: 'GPS_END', facilityType: null, site: '', linked: null,
          latitude: trip.endLatitude, longitude: trip.endLongitude,
          isGpsPoint: true,
        })
      }
      return items
    })
    const mergedEvents = [...facilityEvents, ...gpsEvents].sort((first, second) => {
      const firstTime = Number.isFinite(first.sortTime) ? first.sortTime : 0
      const secondTime = Number.isFinite(second.sortTime) ? second.sortTime : 0
      // 이전 운행 종료와 다음 운행 시작 시각이 같으면 이전 운행을 먼저 표시합니다.
      const firstTrip = tripOrder.get(first.planId) ?? trips.length
      const secondTrip = tripOrder.get(second.planId) ?? trips.length
      return firstTime - secondTime || firstTrip - secondTrip || first.sortOrder - second.sortOrder
    })
    return {
      completed: data.summary.biosecurityStatus === 'FULFILLED', distance: data.summary.totalDistanceKm,
      points: data.coordinates,
      events: mergedEvents,
    }
  }
  const { start, end, region } = filters.value
  return (
    DEMO_VEHICLE_TRACKS.find((item) => {
      const departure = item.events[0].time
      return (
        item.id === vehicleId.value &&
        (!start || departure >= start) &&
        (!end || departure <= end) &&
        (!region || item.region === region)
      )
    }) ?? null
  )
})

// 지도, 이벤트, 요약은 같은 경로 객체를 참조합니다. 소요 시간은 시연 기록의 출발·도착 시간 차이입니다.
const events = computed(() => track.value?.events ?? [])
const resolvedAddresses = reactive({})
// 시설이 아닌 GPS 시작·종료 위치는 위도·경도를 주소로 변환해 위치 열과 지도 라벨에 표시합니다.
watch(events, (items) => {
  for (const item of items) {
    if (!item.isGpsPoint) continue
    const key = coordinateKey(item)
    if (!key || resolvedAddresses[key]) continue
    const cached = getCachedAddress(item)
    if (cached) {
      resolvedAddresses[key] = cached
      continue
    }
    resolveCoordinateAddress(item).then((address) => {
      if (address) resolvedAddresses[key] = address
    })
  }
}, { immediate: true })
function eventLocation(row) {
  if (!row.isGpsPoint) return row.site || '—'
  const key = coordinateKey(row)
  return resolvedAddresses[key] || formatCoordinateText(row) || '—'
}
const departure = computed(() => events.value[0])
const arrival = computed(() => events.value.at(-1))
const visits = computed(() => demoMode ? events.value.length : result.data.value?.summary.visitedFacilityCount ?? 0)
// 이동 경로 판정 안내는 모의 판정과 서버 판정의 문구를 같은 상태 영역으로 전달합니다.
const trackStatusMessage = computed(() => !demoMode ? result.data.value?.summary.statusMessage
  : track.value?.completed
    ? '소독·출입 기록이 정상적으로 연계되었으며, 방역 이행이 완료되었습니다.'
    : '일부 소독·출입 기록의 방역 연계 상태를 확인해야 합니다.')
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
const defaultTrackColor = '#1769e0'
const unlinkedTrackColor = '#586d84'

// 황금각 간격으로 색조를 분산하고 Kakao 지도에 전달할 RGB 색상으로 변환합니다.
function tripColor(index) {
  if (index === 0) return defaultTrackColor
  const hue = ((217 + index * 137.508) % 360) / 60
  const lightness = 0.40 + (index % 5) * 0.035
  const saturation = 0.65 + (Math.floor(index / 5) % 4) * 0.08
  const chroma = (1 - Math.abs(2 * lightness - 1)) * saturation
  const secondary = chroma * (1 - Math.abs(hue % 2 - 1))
  const base = lightness - chroma / 2
  const channels = [
    [chroma, secondary, 0], [secondary, chroma, 0], [0, chroma, secondary],
    [0, secondary, chroma], [secondary, 0, chroma], [chroma, 0, secondary],
  ][Math.floor(hue)]
  return '#' + channels.map((channel) => Math.round((channel + base) * 255).toString(16).padStart(2, '0')).join('')
}

// 운행 ID가 달라지는 지점에서 경로선을 끊고 운행별 색상을 지정합니다.
const trackPaths = computed(() => {
  const paths = []
  const tripStyles = new Map()
  const usedColors = new Set([unlinkedTrackColor])
  let colorIndex = 0
  // 서버에서 실제 gps_track 조회 결과임을 표시한 좌표만 연결합니다.
  const points = (track.value?.points ?? []).filter((point) => demoMode || point?.gpsRecorded === true)
  const hasPlans = points.some((point) => point?.planId != null)
  for (const point of points) {
    const coordinate = mapCoordinate(point)
    if (!coordinate) continue
    const planId = point.planId ?? null
    const current = paths.at(-1)
    if (!current || current.planId !== planId) {
      if (planId != null && !tripStyles.has(planId)) {
        let color
        do {
          color = tripColor(colorIndex)
          colorIndex += 1
        } while (usedColors.has(color))
        usedColors.add(color)
        tripStyles.set(planId, { number: tripStyles.size + 1, color })
      }
      const { number, color } = tripStyles.get(planId) ?? {
        number: null, color: hasPlans ? unlinkedTrackColor : defaultTrackColor,
      }
      paths.push({ planId, number, color, points: [] })
    }
    const path = paths.at(-1)
    if (coordinateKey(path.points.at(-1)) !== coordinateKey(coordinate)) path.points.push(coordinate)
  }
  return paths
})
const pathLegend = computed(() => [...new Map(trackPaths.value
  .filter((path) => path.points.length > 1).map((path) => [path.planId, path])).values()])
const visibleTripCount = computed(() => new Set(trackPaths.value.map((path) => path.planId)).size)
const eventTones = { start: 'green', end: 'red', stop: 'blue' }

// 시설 이벤트는 시설 좌표로 표시하고, GPS 경로의 시작점과 끝점도 지도에서 확인할 수 있게 합니다.
const routeMarkers = computed(() => {
  const markers = events.value.flatMap((event, index) => {
    const point = mapCoordinate(event)
    const tone = eventTone(index)
    return point ? [{
      ...point, id: index,
      label: '지도 ' + (event.type === 'GPS_START' && event.site ? '시작 ' : '') + eventLocation(event),
      tone: eventTones[tone],
      text: eventLabels.value[index],
    }] : []
  })
  const markerPositions = new Set(markers.map(coordinateKey))
  trackPaths.value.forEach(({ points, number }, index) => {
    const prefix = trackPaths.value.length > 1 && number != null ? `${number}회차 ` : ''
    const endpoints = [
      { point: points[0], id: `gps-start-${index}`, label: `${prefix}GPS 시작점`, text: `${prefix}GPS 시작` },
      { point: points.length > 1 ? points.at(-1) : null, id: `gps-end-${index}`, label: `${prefix}GPS 끝점`, text: `${prefix}GPS 끝` },
    ]
    for (const { point, ...marker } of endpoints) {
      if (point && !markerPositions.has(coordinateKey(point))) {
        markers.push({ ...point, ...marker, tone: 'blue', selectable: false })
        markerPositions.add(coordinateKey(point))
      }
    }
  })
  // 같은 좌표의 시작·경유 마커를 각각 클릭할 수 있도록 표시 위치만 조정합니다.
  const markersByPosition = new Map()
  for (const marker of markers) {
    const key = `${marker.latitude},${marker.longitude}`
    if (!markersByPosition.has(key)) markersByPosition.set(key, [])
    markersByPosition.get(key).push(marker)
  }
  for (const samePosition of markersByPosition.values()) {
    if (samePosition.length < 2) continue
    samePosition.forEach((marker, index) => {
      marker.offset = { x: 0, y: (index - (samePosition.length - 1) / 2) * 32 }
    })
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
watch([vehicleId, filters], () => { selectedEvent.value = null })

function selectVehicle(row) {
  pinnedVehicle.value = null
  selectedVehicle.value = row
}

// 조회 버튼으로 기간·지역·차량번호 조건을 일괄 반영하고, 차량번호가 바뀌면 목록 첫 행을 자동 선택합니다.
function search() {
  if (draft.start && draft.end && draft.start > draft.end) {
    error.value = '이동 시작 일시는 종료 일시보다 늦을 수 없습니다.'
    return
  }
  const plateChanged = filters.value.plate !== draft.plate
  error.value = ''
  awaitingTarget.value = false
  filters.value = { ...draft }
  if (plateChanged) {
    pinnedVehicle.value = null
    selectedVehicle.value = null
    page.value = 1
  }
}

function resetFilters() {
  Object.assign(draft, defaults)
  error.value = ''
  awaitingTarget.value = false
  pinnedVehicle.value = null
  selectedVehicle.value = null
  filters.value = { ...defaults }
  page.value = 1
}

function changePage(next) {
  page.value = next
  pinnedVehicle.value = null
  selectedVehicle.value = null
}

// 행과 지도 마커는 이벤트의 같은 순번을 사용해 양쪽에서 선택 상태가 일치합니다.
function toggleEvent(index) {
  selectedEvent.value = selectedEvent.value === index ? null : index
}

// AppDataTable이 전달한 원본 인덱스를 사용해 행의 어느 셀을 눌러도 해당 이벤트를 선택합니다.
function selectEventRow(row, _column, _event, rowIndex) {
  const index =
    typeof rowIndex === 'number' && rowIndex >= 0
      ? rowIndex
      : events.value.findIndex((item) => item === row
        || (row?.id != null ? item.id === row.id : item.time === row?.time && item.site === row?.site))
  if (index >= 0) toggleEvent(index)
}

async function selectMapEvent(index) {
  toggleEvent(index)
  if (selectedEvent.value === null) return
  await nextTick()
  if (selectedEvent.value === index) eventsTable.value?.scrollToRow(index)
}

// 서버의 이벤트 유형을 사용하고 기간 내 첫 행과 마지막 행을 출발·도착으로 추정하지 않습니다.
// 시설 종류가 포함된 응답에서는 일반 출입 기록을 경유 이벤트로 구분합니다.
function eventTone(index) {
  const { type, facilityType } = events.value[index]
  if (type === 'GPS_START' || type === 'DEPARTURE' || (type === 'OUT' && (!facilityType || facilityType === 'DISINFECTION_HUB'))) return 'start'
  if (type === 'GPS_END' || type === 'ARRIVAL' || (type === 'IN' && (!facilityType || facilityType === 'LIVESTOCK_FACILITY'))) return 'end'
  return 'stop'
}

const eventLabels = computed(() => {
  const stopoverNumbers = new Map()
  return events.value.map(({ type, planId }, index) => {
    const planKey = planId ?? null
    const tone = eventTone(index)
    if (tone !== 'stop') {
      stopoverNumbers.delete(planKey)
      stopoverNumbers.delete(null)
    }
    if (type === 'GPS_START') return '시작'
    if (type === 'GPS_END') return '종료'
    if (tone === 'start') return '출발'
    if (tone === 'end') return '도착'
    const stopoverNumber = (stopoverNumbers.get(planKey) ?? 0) + 1
    stopoverNumbers.set(planKey, stopoverNumber)
    return String(stopoverNumber)
  })
})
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

    <!-- 차량 출입 이력 조회와 같은 상단 라벨형 조회 조건 카드를 사용합니다. -->
    <form
      class="vehicle-register__card vehicle-register__filters vehicle-visits__filters vehicle-tracks__filters-bar"
      role="search"
      aria-label="이동 경로 검색 조건"
      @submit.prevent="search"
    >
      <div class="vehicle-visits__range" role="group" aria-label="이동 기간">
        <span>이동 기간</span>
        <input
          v-model="draft.start"
          type="datetime-local"
          aria-label="이동 시작 일시"
          :aria-invalid="Boolean(error)"
        />
        <span aria-hidden="true">~</span>
        <input
          v-model="draft.end"
          type="datetime-local"
          aria-label="이동 종료 일시"
          :aria-invalid="Boolean(error)"
        />
      </div>
      <label
        >지역
        <select v-model="draft.region" aria-label="지역">
          <option value="">전체 지역</option>
          <option v-for="name in provinces" :key="name">{{ name }}</option>
        </select>
      </label>
      <label
        >차량번호
        <input
          v-model.trim="draft.plate"
          type="search"
          aria-label="차량번호 검색"
          placeholder="차량번호를 입력하세요."
        />
      </label>
      <div class="vehicle-visits__actions">
        <button class="vehicle-register__submit" type="submit">조회</button>
        <button class="vehicle-visits__reset" type="button" @click="resetFilters">초기화</button>
      </div>
      <InlineFeedback class="vehicle-register__notice" :message="error" />
    </form>

    <div class="vehicle-tracks__main">
      <!-- 차량 선택부터 지도와 이벤트 확인까지 업무 순서대로 키보드 포커스가 이동합니다. -->
      <section class="vehicle-register__card vehicle-tracks__catalog" aria-labelledby="track-vehicles-title">
        <header class="gps-panel__header">
          <h2 id="track-vehicles-title"><List aria-hidden="true" />차량 목록</h2>
          <small v-if="vehicleCount != null">{{ vehicleCount.toLocaleString('ko-KR') }}대</small>
        </header>
        <div class="app-grid-body vehicle-tracks__table-area" :aria-busy="catalog.pending.value">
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
            @row-click="selectVehicle"
          >
            <ElTableColumn label="차량번호" min-width="96">
              <template #default="{ row }">
                <span class="app-data-table__primary">{{ row.plate }}</span>
              </template>
            </ElTableColumn>
            <ElTableColumn label="등록 상태" min-width="76">
              <template #default="{ row }">
                <span v-if="row.registration === '등록'" class="vehicle-register__badge">{{ row.registration }}</span>
                <span v-else>{{ row.registration }}</span>
              </template>
            </ElTableColumn>
          </AppDataTable>
        </div>
        <AppPagination
          :current-page="page"
          :page-count="pageCount"
          :disabled="catalog.pending.value"
          label="이동 경로 차량 목록 페이지"
          class="vehicle-tracks__pagination"
          @change="changePage"
        />
      </section>
      <section class="vehicle-register__card vehicle-tracks__map-card" aria-labelledby="track-map-title">
        <header class="gps-panel__header">
          <h2 id="track-map-title"><Route aria-hidden="true" />이동 경로 지도</h2>
          <strong v-if="activeVehicle">{{ activeVehicle.plate }}</strong>
        </header>
        <div v-if="track" class="vehicle-tracks__map">
          <KakaoMap
            label="차량 이동 경로 지도"
            :paths="trackPaths"
            :markers="routeMarkers"
            :selected-id="selectedEvent"
            interactive
            @select="selectMapEvent"
          />
          <p v-if="!trackPaths.length" class="kakao-map__notice">수집된 GPS 좌표가 없습니다.</p>
          <p v-else-if="!pathLegend.length" class="kakao-map__notice">
            운행별 서로 다른 위치가 2개 이상 확인되면 이동 경로가 표시됩니다.
          </p>
          <p v-else-if="pathLegend.length < visibleTripCount" class="kakao-map__notice">
            위치가 하나뿐인 운행은 마커만 표시합니다.
          </p>
        </div>
        <div v-else class="vehicle-tracks__empty">
          <ApiQueryStatus :pending="result.pending.value" :error="result.error.value" @retry="result.retry" />
          <template v-if="!result.pending.value && !result.error.value">
            <MapPin aria-hidden="true" />
            <p role="status">
              {{
                !vehicleId
                  ? target && !awaitingTarget ? '연결된 차량 정보가 없습니다. 차량번호를 다시 확인해 주세요.' : '차량 목록에서 경로를 조회할 차량을 선택하세요.'
                  : '조회 조건에 맞는 이동 경로가 없습니다.'
              }}
            </p>
          </template>
        </div>
        <div v-if="track" class="vehicle-tracks__legend" aria-label="이동 경로 범례">
          <span class="vehicle-track-tone--start"><MapPin aria-hidden="true" />출발지</span>
          <span class="vehicle-track-tone--end"><MapPin aria-hidden="true" />도착지</span>
          <span v-if="events.some((_, index) => eventTone(index) === 'stop')" class="vehicle-track-tone--stop"><i aria-hidden="true"></i>경유지</span>
          <span v-for="path in pathLegend" :key="path.planId ?? 'legacy'" :style="{ '--track-tone': path.color }">
            <i class="vehicle-tracks__legend-line" aria-hidden="true"></i>
            {{ visibleTripCount > 1 && path.number != null ? `${path.number}회차 경로` : '이동 경로' }}
          </span>
        </div>
      </section>

      <section class="vehicle-register__card vehicle-tracks__events" aria-labelledby="track-events-title">
        <header class="gps-panel__header">
          <h2 id="track-events-title"><List aria-hidden="true" />이동 경로</h2>
        </header>
        <div v-if="track" class="app-grid-body vehicle-tracks__table-area">
          <AppDataTable
            ref="eventsTable"
            :data="events"
            :current-row-key="selectedEvent ?? ''"
            aria-label="이동 경로"
            empty-text="이동 경로 이벤트가 없습니다."
            height="100%"
            :row-class-name="({ rowIndex }) => (selectedEvent === rowIndex ? 'is-selected' : '')"
            clickable
            @row-click="selectEventRow"
          >
            <ElTableColumn label="순서" width="60">
              <template #default="{ $index }">
                <span class="vehicle-tracks__sequence" :class="'vehicle-track-tone--' + eventTone($index)">{{
                  eventLabels[$index]
                }}</span>
              </template>
            </ElTableColumn>
            <!-- 공통 그리드 행 높이를 유지하도록 날짜와 시간을 한 줄로 표시합니다. -->
            <ElTableColumn label="일시" width="148">
              <template #default="{ row }">
                <span class="vehicle-tracks__event-time">{{ dateText(row.time) }} {{ timeText(row.time) }}</span>
              </template>
            </ElTableColumn>
            <ElTableColumn label="위치" min-width="150" show-overflow-tooltip>
              <template #default="{ row }">
                <span class="app-data-table__primary">{{ eventLocation(row) }}</span>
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
          {{ trackStatusMessage }}
        </p>
        <p v-else class="vehicle-tracks__empty">조회한 경로의 출입·소독 이벤트가 여기에 표시됩니다.</p>
      </section>
    </div>
  </div>
</template>
