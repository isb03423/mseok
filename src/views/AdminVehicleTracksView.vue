<!-- 관리자의 차량 이동 경로 조회 화면 -->

<script setup>
import { computed, ref } from 'vue'
import {
  ArrowRight,
  CarFront,
  CircleCheck,
  Clock3,
  List,
  MapPin,
  Route,
  ShieldCheck,
  TriangleAlert,
  Truck,
  Warehouse,
} from 'lucide-vue-next'
import { DEMO_VEHICLE_TRACKS } from '../api/adminVehicleTrackDemo.js'
import { DISTRICTS_BY_PROVINCE } from '../constants/koreanDistricts.js'

const start = ref('2026-12-10T00:00')
const end = ref('2026-12-10T23:59')
const vehicleId = ref(DEMO_VEHICLE_TRACKS[0].id)
const region = ref('')
const routeType = ref('')
const selectedEvent = ref(null)
const zoom = ref(1)
const provinces = Object.keys(DISTRICTS_BY_PROVINCE)

// ISO 형식의 날짜 문자열끼리 비교해 출발 시간이 선택한 조회 기간에 들어오는 경로를 찾습니다.
const invalidRange = computed(() => Boolean(start.value && end.value && start.value > end.value))
const track = computed(() => {
  if (invalidRange.value) return null
  return (
    DEMO_VEHICLE_TRACKS.find((item) => {
      const departure = item.events[0].time
      return (
        item.id === vehicleId.value &&
        (!start.value || departure >= start.value) &&
        (!end.value || departure <= end.value) &&
        (!region.value || item.region === region.value) &&
        (!routeType.value || item.completed === (routeType.value === 'complete'))
      )
    }) ?? null
  )
})

// 지도, 이벤트, 요약은 같은 경로 객체를 참조합니다. 소요 시간은 시연 기록의 출발·도착 시간 차이입니다.
const events = computed(() => track.value?.events ?? [])
const departure = computed(() => events.value[0])
const arrival = computed(() => events.value.at(-1))
const visits = computed(() => events.value.filter((event) => event.type !== '이동 시작').length)
const stopovers = computed(() => events.value.filter((event) => event.type === '시설 방문').length)
const elapsed = computed(() => {
  if (!departure.value || !arrival.value) return ''
  const minutes =
    (Date.parse(arrival.value.time + '+09:00') - Date.parse(departure.value.time + '+09:00')) /
    60000
  return `${Math.floor(minutes / 60)}시간 ${minutes % 60}분`
})
const routePoints = computed(
  () => track.value?.points.map((point) => point.join(',')).join(' ') ?? '',
)
const dateText = (time) => time.replaceAll('-', '.').replace('T', ' ')
const compliance = computed(() => (track.value?.completed ? '이행 완료' : '확인 필요'))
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

function resetSelection() {
  selectedEvent.value = null
  zoom.value = 1
}

// 행과 지도 마커는 이벤트의 같은 순번을 사용해 양쪽에서 선택 상태가 일치합니다.
function toggleEvent(index) {
  selectedEvent.value = selectedEvent.value === index ? null : index
}

function changeZoom(delta) {
  zoom.value = Math.max(1, Math.min(1.8, Number((zoom.value + delta).toFixed(1))))
}

function eventTone(index) {
  if (index === 0) return 'start'
  return index === events.value.length - 1 ? 'end' : 'stop'
}
</script>

<template>
  <div class="vehicle-register vehicle-tracks">
    <p class="overview-intro">
      차량의 이동 경로와 소독·출입 기록을 연계하여 이동 이력을 확인합니다.
    </p>

    <!-- 시안처럼 별도 조회 버튼 없이 선택한 조건을 바로 적용합니다. -->
    <form
      class="vehicle-register__card vehicle-register__filters vehicle-tracks__filters"
      @submit.prevent
      @change="resetSelection"
    >
      <div class="vehicle-tracks__date" role="group" aria-label="조회 기간">
        <strong>조회 기간</strong>
        <input v-model="start" type="datetime-local" aria-label="경로 조회 시작 일시" />
        <span aria-hidden="true">~</span>
        <input v-model="end" type="datetime-local" aria-label="경로 조회 종료 일시" />
      </div>
      <label
        >차량번호
        <select v-model="vehicleId">
          <option v-for="item in DEMO_VEHICLE_TRACKS" :key="item.id" :value="item.id">
            {{ item.plate }}
          </option>
        </select>
      </label>
      <label
        >지역
        <select v-model="region">
          <option value="">전체 지역</option>
          <option v-for="name in provinces" :key="name">{{ name }}</option>
        </select>
      </label>
      <label
        >경로 유형
        <select v-model="routeType">
          <option value="">전체</option>
          <option value="complete">이행 완료</option>
          <option value="review">확인 필요</option>
        </select>
      </label>
      <p v-if="invalidRange" class="vehicle-register__notice" role="alert">
        조회 시작은 종료보다 늦을 수 없습니다.
      </p>
    </form>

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
            <span
              class="vehicle-register__badge"
              :class="{ 'vehicle-register__badge--pending': !track.completed }"
              >{{ item.value }}</span
            >
          </p>
          <p v-else>
            <strong>{{ item.value }}</strong> {{ item.unit }}
          </p>
        </div>
      </article>
    </div>

    <template v-if="track">
      <div class="vehicle-tracks__main">
        <section
          class="vehicle-register__card vehicle-tracks__map-card"
          aria-label="차량 이동 경로 지도"
        >
          <!-- 시연용 도식과 경로를 같은 좌표 공간에 배치해 확대할 때 마커와 선이 함께 움직입니다. -->
          <div class="vehicle-tracks__map">
            <div class="vehicle-tracks__map-layer" :style="{ scale: zoom }">
              <svg viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true">
                <path
                  class="vehicle-tracks__land"
                  d="M24 0H100V100H31l-3-8-8-2 1-7-5-2-3-7 4-7-4-4 3-7-7-5 4-5-2-4 6-5-4-6 5-2-4-8 5-4-2-8 5-3z M4 21l5 2-1 6-4 2-3-5z M7 49l2 1 1 5-3 1-3-3z M9 60l3 4-4 1z"
                />
                <path
                  class="vehicle-tracks__parks"
                  d="M46 0l5 6-4 9-9-4-8 3-6-6 2-8zM57 12l7-9 11 5 4 8-6 8-10-5zM80 12l10 1 10 7v15l-10 2-6-8 3-6zM51 51l13-4 8 8-3 7-12 4-7-7zM77 59l12-7 11 3v17l-10 4-3-6-9 2zM34 79l8-6 7 7-1 8-11 8-8-4zM68 83l11-7 13 7 8 8v9H84l-9-5z"
                />
                <path
                  class="vehicle-tracks__roads"
                  d="M27 0l9 13 13 3 8 6 16-1 17 10 10-3M69 0l-1 13 5 8 4 13-4 15 6 12 8 10 13 3M49 0l-3 18-7 11 2 12 15 4 17 4 14-2 13 6M20 27l13 2 13 7 14-3 17 1 16 2M22 48l11-2 7 12 18 5 9 11 11 2 10 14 12 3M16 72l13-4 11-10m-7 10 4 11-5 9 10 12m16-37 4 15-9 22m7-67 5-14 10-14m-35 6-9 10-7 14M87 47l6 13 7 3"
                />
                <path
                  class="vehicle-tracks__waterways"
                  d="M17 35l11 13 10 5 12-2 9 5 9-1 9-8 15 3 8-6M25 86l13-5 17 2 16-5 19 4 10-1M18 12l10-3 10 4 15-3 8-6"
                />
                <polyline class="vehicle-tracks__line" :points="routePoints" />
              </svg>
              <span class="vehicle-tracks__place" style="left: 40%; top: 6%">당진시</span>
              <span class="vehicle-tracks__place" style="left: 28%; top: 18%">서산시</span>
              <span class="vehicle-tracks__place" style="left: 79%; top: 17%">천안시</span>
              <span class="vehicle-tracks__place" style="left: 65%; top: 23%">아산시</span>
              <span class="vehicle-tracks__place" style="left: 59%; top: 34%">예산군</span>
              <span class="vehicle-tracks__place" style="left: 45%; top: 50%">홍성군</span>
              <span class="vehicle-tracks__place" style="left: 31%; top: 72%">보령시</span>
              <span class="vehicle-tracks__place" style="left: 66%; top: 65%">공주시</span>
              <span class="vehicle-tracks__place" style="left: 84%; top: 55%">세종특별자치시</span>
              <span class="vehicle-tracks__place" style="left: 80%; top: 90%">논산시</span>
              <button
                v-for="(event, index) in events"
                :key="event.time"
                class="vehicle-tracks__marker"
                :class="'vehicle-track-tone--' + eventTone(index)"
                :style="{ left: event.x + '%', top: event.y + '%' }"
                type="button"
                :aria-label="'지도 ' + event.site"
                :aria-pressed="selectedEvent === index"
                @click="toggleEvent(index)"
              >
                <span class="vehicle-tracks__pin" aria-hidden="true"></span>
                <span class="vehicle-tracks__map-tag">
                  <template v-if="eventTone(index) === 'stop'"
                    ><small>{{ event.time.slice(11) }}</small
                    >{{ event.site }}</template
                  >
                  <template v-else>{{ eventTone(index) === 'start' ? '출발' : '도착' }}</template>
                </span>
              </button>
            </div>
            <div class="vehicle-tracks__zoom" aria-label="지도 확대 및 축소">
              <button
                type="button"
                aria-label="경로 지도 확대"
                :disabled="zoom >= 1.8"
                @click="changeZoom(0.2)"
              >
                +
              </button>
              <button
                type="button"
                aria-label="경로 지도 축소"
                :disabled="zoom <= 1"
                @click="changeZoom(-0.2)"
              >
                −
              </button>
            </div>
          </div>
          <div class="vehicle-tracks__legend" aria-label="이동 경로 범례">
            <span class="vehicle-track-tone--start"><MapPin aria-hidden="true" />출발지</span>
            <span class="vehicle-track-tone--end"><MapPin aria-hidden="true" />도착지</span>
            <span class="vehicle-track-tone--stop"><i aria-hidden="true"></i>경유지</span>
            <span class="vehicle-track-tone--stop"
              ><i class="vehicle-tracks__legend-line" aria-hidden="true"></i>이동 경로</span
            >
          </div>
        </section>

        <section
          class="vehicle-register__card vehicle-tracks__events"
          aria-labelledby="track-events-title"
        >
          <header class="gps-panel__header">
            <h2 id="track-events-title"><List aria-hidden="true" />이동 경로 이벤트 목록</h2>
          </header>
          <div class="vehicle-register__table">
            <table aria-label="이동 경로 이벤트 목록">
              <thead>
                <tr>
                  <th scope="col">순서</th>
                  <th scope="col">일시</th>
                  <th scope="col">구분</th>
                  <th scope="col">시설명</th>
                  <th scope="col">상세 정보</th>
                  <th scope="col">방역 연계</th>
                </tr>
              </thead>
              <tbody>
                <tr
                  v-for="(event, index) in events"
                  :key="event.time"
                  :class="{ 'vehicle-tracks__event--selected': selectedEvent === index }"
                >
                  <td>
                    <span
                      class="vehicle-tracks__sequence"
                      :class="'vehicle-track-tone--' + eventTone(index)"
                      >{{
                        index === 0 ? '출발' : index === events.length - 1 ? '도착' : index + 1
                      }}</span
                    >
                  </td>
                  <td>{{ dateText(event.time) }}</td>
                  <td>{{ event.type }}</td>
                  <th scope="row">
                    <button
                      class="vehicle-register__row-button"
                      type="button"
                      :aria-pressed="selectedEvent === index"
                      @click="toggleEvent(index)"
                    >
                      {{ event.site }}
                    </button>
                  </th>
                  <td>{{ event.detail }}</td>
                  <td>
                    <span
                      v-if="event.linked !== null"
                      class="vehicle-register__badge"
                      :class="{ 'vehicle-register__badge--pending': !event.linked }"
                      >{{ event.linked ? '확인' : '확인 중' }}</span
                    ><span v-else>–</span>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
          <p
            class="vehicle-tracks__notice"
            :class="{ 'vehicle-tracks__notice--pending': !track.completed }"
          >
            <component :is="track.completed ? CircleCheck : TriangleAlert" aria-hidden="true" />
            {{
              track.completed
                ? '소독·출입 기록이 정상적으로 연계되었으며, 방역 이행이 완료되었습니다.'
                : '일부 소독·출입 기록의 방역 연계 상태를 확인해야 합니다.'
            }}
          </p>
        </section>
      </div>

      <div class="vehicle-tracks__footer">
        <section class="vehicle-register__card">
          <header class="gps-panel__header">
            <h2><Truck aria-hidden="true" />차량 정보</h2>
          </header>
          <dl class="vehicle-tracks__facts">
            <div>
              <dt>차량번호</dt>
              <dd>{{ track.plate }}</dd>
            </div>
            <div>
              <dt>차량 용도</dt>
              <dd>{{ track.purpose }}</dd>
            </div>
            <div>
              <dt>등록지역</dt>
              <dd>{{ track.registeredAt }}</dd>
            </div>
            <div>
              <dt>GPS 장착</dt>
              <dd>
                <span class="vehicle-register__badge">{{ track.gps }}</span>
              </dd>
            </div>
            <div>
              <dt>등록 상태</dt>
              <dd>
                <span class="vehicle-register__badge">{{ track.registration }}</span>
              </dd>
            </div>
          </dl>
        </section>
        <section class="vehicle-register__card">
          <header class="gps-panel__header">
            <h2><Route aria-hidden="true" />이동 요약</h2>
          </header>
          <dl class="vehicle-tracks__facts vehicle-tracks__facts--route">
            <div>
              <dt>출발지</dt>
              <dd>{{ departure.site }}</dd>
            </div>
            <ArrowRight aria-hidden="true" />
            <div>
              <dt>도착지</dt>
              <dd>{{ arrival.site }}</dd>
            </div>
            <div>
              <dt>경유 시설</dt>
              <dd>{{ stopovers }} 개소</dd>
            </div>
            <div>
              <dt>방역 이행</dt>
              <dd>
                <span
                  class="vehicle-register__badge"
                  :class="{ 'vehicle-register__badge--pending': !track.completed }"
                  >{{ compliance }}</span
                >
              </dd>
            </div>
          </dl>
        </section>
      </div>
    </template>
    <p v-else class="vehicle-register__card vehicle-tracks__empty" role="status">
      조회 조건에 맞는 이동 경로가 없습니다.
    </p>
  </div>
</template>
