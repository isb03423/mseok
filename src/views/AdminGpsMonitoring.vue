<!-- 관리자 실시간 GPS 관제 -->

<script setup>
import { computed, nextTick, ref, watch } from 'vue'
import {
  ChartNoAxesColumn,
  ChevronLeft,
  ChevronRight,
  CirclePause,
  List,
  MapPin,
  Maximize,
  Minimize,
  Satellite,
  Search,
  SlidersHorizontal,
  TriangleAlert,
  Truck,
  WifiOff,
} from 'lucide-vue-next'
import { GPS_STATES, GPS_SUMMARY, GPS_VEHICLES } from '../api/adminGpsDemo.js'

const PAGE_SIZE = 10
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
const selectedId = ref(GPS_VEHICLES[0].id)
const zoom = ref(1)
const enlarged = ref(false)
const mapToggle = ref(null)

// 지도 체크박스, 목록 필터, 차량번호 검색이 같은 목록을 거릅니다. 지도에는 페이지에 관계없이 일치 차량을 표시합니다.
const matchingVehicles = computed(() =>
  GPS_VEHICLES.filter(
    (vehicle) =>
      activeStates.value.includes(vehicle.status) &&
      (!listState.value || vehicle.status === listState.value) &&
      vehicle.plate.replace(/\s/g, '').includes(query.value.replace(/\s/g, '')),
  ),
)
const totalPages = computed(() => Math.max(1, Math.ceil(matchingVehicles.value.length / PAGE_SIZE)))
const pageVehicles = computed(() =>
  matchingVehicles.value.slice((page.value - 1) * PAGE_SIZE, page.value * PAGE_SIZE),
)
const selected = computed(() =>
  matchingVehicles.value.find((vehicle) => vehicle.id === selectedId.value),
)

// 필터가 바뀌면 선택 차량이 있는 페이지를 엽니다. 선택이 사라졌다면 첫 번째 결과를 표시합니다.
watch(matchingVehicles, (vehicles) => {
  const selectionIndex = vehicles.findIndex((vehicle) => vehicle.id === selectedId.value)
  if (selectionIndex < 0) selectedId.value = vehicles[0]?.id ?? ''
  page.value = selectionIndex > 0 ? Math.floor(selectionIndex / PAGE_SIZE) + 1 : 1
})

function openVehicle(id) {
  selectedId.value = id
  const index = matchingVehicles.value.findIndex((vehicle) => vehicle.id === id)
  page.value = Math.floor(index / PAGE_SIZE) + 1
}

function changeZoom(delta) {
  zoom.value = Math.max(1, Math.min(1.8, Number((zoom.value + delta).toFixed(1))))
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

// 선택 차량의 속도(0~100km/h)를 SVG 높이에 맞춰 변환해 선과 채움 영역을 그립니다.
const speedCoordinates = computed(() =>
  (selected.value?.speeds ?? []).map((speed, index, speeds) => [
    42 + (index * 292) / (speeds.length - 1),
    144 - speed * 1.2,
  ]),
)
const speedLine = computed(() => speedCoordinates.value.map(([x, y]) => `${x},${y}`).join(' '))
const speedArea = computed(() => `42,144 ${speedLine.value} 334,144`)

const mapLabels = [
  ['서울', 35, 25],
  ['경기', 39, 32],
  ['강원', 59, 27],
  ['충북', 50, 43],
  ['충남', 29, 50],
  ['세종', 41, 50],
  ['대전', 43, 56],
  ['경북', 64, 53],
  ['전북', 34, 61],
  ['대구', 63, 64],
  ['울산', 74, 68],
  ['경남', 53, 74],
  ['광주', 28, 76],
  ['부산', 70, 79],
  ['전남', 34, 84],
  ['제주', 34, 95],
]
</script>

<template>
  <div class="vehicle-register gps-monitor">
    <p class="overview-intro">전국 축산관계차량의 실시간 위치와 운행 상태를 모니터링합니다.</p>
    <div class="vehicle-register__summary gps-monitor__summary" aria-label="GPS 관제 현황">
      <article
        v-for="item in GPS_SUMMARY"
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
      <!-- 지도 그림과 마커를 같은 층에 두어 확대할 때 둘이 함께 움직입니다. -->
      <section
        class="vehicle-register__card gps-monitor__map"
        :class="{ 'gps-monitor__map--enlarged': enlarged }"
        @keydown.esc="handleMapEscape"
      >
        <header class="gps-panel__header">
          <h2><Satellite aria-hidden="true" /> 전국 실시간 차량 위치</h2>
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
        </header>
        <div class="gps-map__filters" role="group" aria-label="지도 차량 상태">
          <label>
            <input
              v-model="allStatesSelected"
              :indeterminate.prop="activeStates.length > 0 && !allStatesSelected"
              type="checkbox"
            />
            전체
          </label>
          <label v-for="(state, key) in GPS_STATES" :key="key" :class="'gps-state--' + key">
            <input v-model="activeStates" type="checkbox" :value="key" /> {{ state.label }}
          </label>
        </div>
        <div class="gps-map">
          <div class="gps-map__layer" :style="{ scale: zoom }">
            <!-- 화면 시연을 위한 한반도 도식입니다. 실제 지도 서비스에 요청을 보내지 않습니다. -->
            <svg viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true">
              <path
                class="gps-map__land"
                d="M53 4L59 3l4 5 3 8 6 7 3 10 5 9 1 9 4 8-2 9-6 5 1 6-5 3-2 6-8 1-5-2-6 3-8-1-6 3-5-1-6 3-6-3-2-4-5-1 1-6-4-4 3-5-3-4 2-7-3-3 3-4-2-5 5-6-4-4 6-4-2-5 5-3-1-7 6-4-2-6 6-2 5-5 6 2 5-5zM27 94l4-3 7 1 2 2-3 3-7 1zM12 69l2-1 1 3-2 2zM14 79l3 1-1 3-3-1zM20 87l4 1-2 3-3-1z"
              />
              <path
                class="gps-map__parks"
                d="M58 9l7 7 4 13 5 9-6 7-10-4-3-13-7-7z M62 52l9-5 10 11-3 10-12 5-9-7z M23 65l7-5 9 4 1 9-10 6-8-3z M23 19l8-5 8 3-4 10-12 1z"
              />
              <path
                class="gps-map__boundary"
                d="M23 23l15 7 10-5 13 6 10-2M18 36l15 2 5-8m-5 8 2 10 13 4 8-10 18 3m-26 7-4 10 8 10 22-7m-30-3-12-6-14 8m34 8-9 10-18-3m18 3 4 8m12-17 11 10m-22-41-3-15"
              />
              <path
                class="gps-map__roads"
                d="M28 16l4 12 4 10 7 6 8 8 10 5 10 8 1 14M29 24l-7 13 6 10-3 10 6 14-3 9 6 6M26 50l13-1 9 6 10-7 12-9M31 71l12-2 9 5 15 3M36 30l12-9 13 1 8 11M40 83l7-9 3-13 8-11 3-15"
              />
            </svg>
            <span
              v-for="[label, x, y] in mapLabels"
              :key="label"
              class="gps-map__label"
              :style="{ left: x + '%', top: y + '%' }"
              aria-hidden="true"
              >{{ label }}</span
            >
            <button
              v-for="vehicle in matchingVehicles"
              :key="vehicle.id"
              type="button"
              class="gps-map__marker"
              :class="'gps-state--' + vehicle.status"
              :style="{ left: vehicle.x + '%', top: vehicle.y + '%' }"
              :aria-label="'지도 차량 ' + vehicle.plate"
              :aria-pressed="selectedId === vehicle.id"
              :title="vehicle.plate + ' · ' + GPS_STATES[vehicle.status].label"
              @click="openVehicle(vehicle.id)"
            >
              <component
                :is="
                  vehicle.status === 'alert'
                    ? TriangleAlert
                    : vehicle.status === 'offline'
                      ? WifiOff
                      : Truck
                "
                aria-hidden="true"
              />
            </button>
          </div>
          <p v-if="!matchingVehicles.length" class="gps-map__empty">표시할 차량이 없습니다.</p>
          <div class="gps-map__zoom" aria-label="지도 확대 및 축소">
            <button
              class="gps-panel__button"
              type="button"
              aria-label="지도 확대"
              :disabled="zoom >= 1.8"
              @click="changeZoom(0.2)"
            >
              +
            </button>
            <button
              class="gps-panel__button"
              type="button"
              aria-label="지도 축소"
              :disabled="zoom <= 1"
              @click="changeZoom(-0.2)"
            >
              −
            </button>
          </div>
          <dl class="gps-map__legend">
            <div>
              <dt>전체</dt>
              <dd>86,247대</dd>
            </div>
            <div v-for="(state, key) in GPS_STATES" :key="key" :class="'gps-state--' + key">
              <dt><span aria-hidden="true"></span>{{ state.label }}</dt>
              <dd>{{ state.count }}대</dd>
            </div>
          </dl>
        </div>
      </section>

      <section class="vehicle-register__card gps-monitor__list" aria-labelledby="gps-list-title">
        <header class="gps-panel__header">
          <h2 id="gps-list-title">
            <List aria-hidden="true" /> 차량 목록 <small>(전체 86,247대)</small>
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
          <table aria-label="GPS 관제 차량 목록">
            <thead>
              <tr>
                <th scope="col">차량번호</th>
                <th scope="col">상태</th>
                <th scope="col">현재 위치(시·군)</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="vehicle in pageVehicles"
                :key="vehicle.id"
                :class="{ 'vehicle-register__selected': selectedId === vehicle.id }"
                @click="openVehicle(vehicle.id)"
              >
                <th scope="row">
                  <button
                    class="vehicle-register__row-button"
                    type="button"
                    :aria-pressed="selectedId === vehicle.id"
                    @click.stop="openVehicle(vehicle.id)"
                  >
                    {{ vehicle.plate }}
                  </button>
                </th>
                <td>
                  <span class="gps-status" :class="'gps-state--' + vehicle.status">{{
                    GPS_STATES[vehicle.status].label
                  }}</span>
                </td>
                <td>{{ vehicle.region }}</td>
              </tr>
              <tr v-if="!pageVehicles.length">
                <td colspan="3" class="vehicle-register__empty">검색 결과가 없습니다.</td>
              </tr>
            </tbody>
          </table>
        </div>
        <nav
          v-if="totalPages > 1"
          class="vehicle-register__pagination"
          aria-label="관제 차량 목록 페이지"
        >
          <button type="button" aria-label="이전 페이지" :disabled="page === 1" @click="page--">
            <ChevronLeft aria-hidden="true" />
          </button>
          <button
            v-for="number in totalPages"
            :key="number"
            type="button"
            :aria-current="page === number ? 'page' : undefined"
            @click="page = number"
          >
            {{ number }}
          </button>
          <button
            type="button"
            aria-label="다음 페이지"
            :disabled="page === totalPages"
            @click="page++"
          >
            <ChevronRight aria-hidden="true" />
          </button>
        </nav>
      </section>

      <!-- 상세와 그래프는 같은 선택 차량을 참조하므로 지도나 표 어디에서 선택해도 함께 갱신됩니다. -->
      <section
        class="vehicle-register__card gps-monitor__detail"
        aria-labelledby="gps-detail-title"
      >
        <header class="gps-panel__header">
          <h2 id="gps-detail-title"><Truck aria-hidden="true" /> 선택 차량 상세정보</h2>
        </header>
        <template v-if="selected">
          <div class="gps-detail__identity">
            <div>
              <strong>{{ selected.plate }}</strong><span
                class="gps-status"
                :class="'gps-state--' + selected.status"
                >{{ GPS_STATES[selected.status].label }}</span
              >
            </div>
            <small>최종 수신<br />{{ selected.receivedAt }}</small>
          </div>
          <dl class="gps-detail__properties">
            <div>
              <dt>차량 용도</dt>
              <dd>{{ selected.purpose }}</dd>
            </div>
            <div>
              <dt>GPS 상태</dt>
              <dd>{{ selected.status === 'offline' ? '미수신' : '정상 수신' }}</dd>
            </div>
            <div>
              <dt>소유 지역</dt>
              <dd>{{ selected.region }}</dd>
            </div>
            <div>
              <dt>현재 속도</dt>
              <dd>{{ selected.speed === null ? '기록 없음' : selected.speed + ' km/h' }}</dd>
            </div>
            <div>
              <dt>현재 위치</dt>
              <dd>
                {{
                  selected.status === 'offline'
                    ? '마지막 위치 · ' + selected.position
                    : selected.position
                }}
              </dd>
            </div>
            <div>
              <dt>최근 소독시설</dt>
              <dd>{{ selected.disinfectionSite || '기록 없음' }}</dd>
            </div>
            <div>
              <dt>최근 출입시설</dt>
              <dd>{{ selected.entrySite || '기록 없음' }}</dd>
            </div>
            <div>
              <dt>소독 이력</dt>
              <dd>
                {{
                  selected.certificate
                    ? '소독 완료 (필증번호: ' + selected.certificate + ')'
                    : '기록 없음'
                }}
              </dd>
            </div>
          </dl>
          <div class="gps-detail__chart">
            <h3><ChartNoAxesColumn aria-hidden="true" /> 최근 3시간 이동 현황</h3>
            <svg
              v-if="speedCoordinates.length"
              viewBox="0 0 350 178"
              role="img"
              :aria-label="selected.plate + ' 최근 3시간 속도 추이'"
            >
              <path
                class="gps-chart__grid"
                d="M42 24h292M42 48h292M42 72h292M42 96h292M42 120h292M42 144h292M42 24v120"
              />
              <polygon class="gps-chart__area" :points="speedArea" />
              <polyline class="gps-chart__line" :points="speedLine" />
              <g class="gps-chart__labels">
                <text x="7" y="13">km/h</text>
                <text
                  v-for="(tick, index) in [100, 80, 60, 40, 20, 0]"
                  :key="tick"
                  x="34"
                  :y="28 + 24 * index"
                  text-anchor="end"
                >
                  {{ tick }}
                </text>
                <text
                  v-for="(label, index) in [
                    '11:30',
                    '12:00',
                    '12:30',
                    '13:00',
                    '13:30',
                    '14:00',
                    '14:30',
                  ]"
                  :key="label"
                  :x="42 + index * 48.66"
                  y="161"
                  text-anchor="middle"
                >
                  {{ label }}
                </text>
              </g>
            </svg>
            <p v-else>수신된 속도 데이터가 없습니다.</p>
          </div>
        </template>
        <p v-else class="gps-detail__empty">표시할 차량이 없습니다.</p>
      </section>
    </div>
  </div>
</template>
