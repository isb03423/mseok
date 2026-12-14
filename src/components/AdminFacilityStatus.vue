<script setup>
import { computed, nextTick, ref } from 'vue'
import { Search } from 'lucide-vue-next'
import { DISTRICTS_BY_PROVINCE } from '../constants/koreanDistricts.js'

// 화면마다 다른 집계·목록·문구는 부모에서 받습니다. 검색과 지도 선택 동작은 여기에서 같이 관리합니다.
const props = defineProps({
  config: { type: Object, required: true },
  stats: { type: Array, required: true },
  items: { type: Array, required: true },
  states: { type: Object, required: true },
  markerIcon: { type: Object, required: true },
})

const province = ref('')
const query = ref('')
const selectedId = ref('')
const zoom = ref(1)
const table = ref(null)
const provinces = Object.keys(DISTRICTS_BY_PROVINCE)
const fmt = new Intl.NumberFormat('ko-KR')

// 같은 목록에서 지도 마커와 표를 만들기 때문에 지역·검색어 조건이 두 곳에 같이 적용됩니다.
const facilities = computed(() =>
  props.items.filter(
    (item) =>
      (!province.value || item.province === province.value) &&
      item.name.replace(/\s/g, '').includes(query.value.replace(/\s/g, '')),
  ),
)

function resetSelection() {
  selectedId.value = ''
  if (table.value) table.value.scrollTop = 0
}

// 지도에서 시설을 고르면 같은 시설의 행을 강조하고 표 안에서 해당 행이 보이도록 스크롤합니다.
async function selectFacility(id, fromMap = false) {
  selectedId.value = selectedId.value === id ? '' : id
  if (!fromMap || !selectedId.value) return
  await nextTick()
  const container = table.value
  const row = container?.querySelector('tr[data-facility="' + id + '"]')
  if (!container || !row) return
  const top = row.getBoundingClientRect().top - container.getBoundingClientRect().top
  if (top < 0 || top + row.clientHeight > container.clientHeight) container.scrollTop += top
}

function changeZoom(delta) {
  zoom.value = Math.max(1, Math.min(1.8, Number((zoom.value + delta).toFixed(1))))
}
</script>

<template>
  <div class="vehicle-register facility-overview" :class="config.variant">
    <p class="overview-intro">{{ config.description }}</p>

    <!-- 상단에는 전국 단위 집계, 목록 제목에는 현재 조회된 시연 시설 수를 표시합니다. -->
    <div
      class="vehicle-register__summary facility-overview__summary"
      :aria-label="config.entity + ' 운영 집계'"
    >
      <article
        v-for="stat in stats"
        :key="stat.title"
        class="vehicle-register__card facility-overview__stat"
        :class="'facility-tone--' + stat.tone"
      >
        <div>
          <h2>{{ stat.title }}</h2>
          <p>
            <strong>{{ fmt.format(stat.count) }}</strong> {{ stat.unit ?? '개소' }}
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

    <div class="facility-overview__body">
      <section
        class="vehicle-register__card facility-overview__map-card"
        :aria-label="config.entity + ' 분포 지도'"
      >
        <div class="facility-overview__map">
          <!-- 지도 도식과 마커에 같은 확대를 적용해 확대해도 서로 어긋나지 않도록 합니다. -->
          <div class="facility-overview__map-layer" :style="{ scale: zoom }">
            <svg viewBox="50 22 168 217" preserveAspectRatio="none" aria-hidden="true">
              <path
                class="facility-overview__land"
                d="M150 24l10 9 11 17 13 14 8 19 8 17-2 14 5 17-3 17-9 12-10 6 1 12-10 8-14-1-8 10-14-2-8 9-10-1-5 14-13-4-7 4-5-8-13 6-8-9 5-10-9-8-5-14 4-10-6-10 8-10-3-10 11-12-4-9 7-8-5-9 10-4 3-10 16-3 5-8 17 2 7-7 13 2z M144 222l8-6 16 1 5 7-10 6-15-2z"
              />
              <path
                class="facility-overview__boundary"
                d="M88 68l25 19 18-19 30-3m-47 22-4 27 18 12 24-10 34-7m-76 5-29 12m47 0 2 28-22 16-30-8m52-8 26-13 40 8m-66 5 14 27 30 3m-66-14 2 23-17 13"
              />
            </svg>
            <button
              v-for="item in facilities"
              :key="item.id"
              type="button"
              class="facility-overview__marker"
              :class="'facility-tone--' + item.status"
              :style="{
                left: ((item.x - 50) / 168) * 100 + '%',
                top: ((item.y - 22) / 217) * 100 + '%',
              }"
              :aria-label="'지도 ' + item.name"
              :aria-pressed="selectedId === item.id"
              :title="item.name + ' · ' + states[item.status].summary"
              @click="selectFacility(item.id, true)"
            >
              <component :is="markerIcon" aria-hidden="true" />
            </button>
          </div>
          <p v-if="!facilities.length" class="facility-overview__map-empty">
            표시할 {{ config.emptySubject }} 없습니다.
          </p>
          <div class="facility-overview__zoom">
            <button
              class="gps-panel__button"
              type="button"
              aria-label="시설 지도 확대"
              :disabled="zoom >= 1.8"
              @click="changeZoom(0.2)"
            >
              +
            </button>
            <button
              class="gps-panel__button"
              type="button"
              aria-label="시설 지도 축소"
              :disabled="zoom <= 1"
              @click="changeZoom(-0.2)"
            >
              −
            </button>
          </div>
        </div>
        <div
          v-if="config.showLegend"
          class="facility-overview__legend"
          aria-label="시설 운영 상태 범례"
        >
          <span v-for="(state, key) in states" :key="key" :class="'facility-tone--' + key">
            <i aria-hidden="true"></i>{{ state.summary }}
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
        <div class="facility-overview__filters">
          <select v-model="province" aria-label="시설 지역" @change="resetSelection">
            <option value="">전체 지역</option>
            <option v-for="name in provinces" :key="name">{{ name }}</option>
          </select>
          <label class="vehicle-register__plate-search">
            <Search aria-hidden="true" />
            <input
              v-model.trim="query"
              type="search"
              :aria-label="config.searchLabel"
              :placeholder="config.searchLabel"
              @input="resetSelection"
            />
          </label>
        </div>
        <div ref="table" class="vehicle-register__table facility-overview__table">
          <table :aria-label="config.entity + ' 목록'">
            <thead>
              <tr>
                <th scope="col">{{ config.nameColumn }}</th>
                <th scope="col">지역</th>
                <th scope="col">운영 상태</th>
                <th scope="col">{{ config.countColumn }}</th>
                <th scope="col">최근 점검일</th>
              </tr>
            </thead>
            <tbody>
              <!-- 행은 마우스로 선택하고 시설명 버튼은 키보드로도 같은 마커를 강조할 수 있게 합니다. -->
              <tr
                v-for="item in facilities"
                :key="item.id"
                :data-facility="item.id"
                :class="{ 'facility-overview__selected': selectedId === item.id }"
                @click="selectFacility(item.id)"
              >
                <th scope="row">
                  <button
                    class="vehicle-register__row-button"
                    type="button"
                    :aria-pressed="selectedId === item.id"
                    @click.stop="selectFacility(item.id)"
                  >
                    {{ item.name }}
                  </button>
                </th>
                <td>{{ item.province }} {{ item.district }}</td>
                <td>
                  <span class="facility-overview__badge" :class="'facility-tone--' + item.status">{{
                    states[item.status].label
                  }}</span>
                </td>
                <td>{{ fmt.format(item.count) }}{{ config.countUnit }}</td>
                <td>{{ item.inspectedAt }}</td>
              </tr>
              <tr v-if="!facilities.length">
                <td colspan="5" class="vehicle-register__empty">
                  검색 조건에 맞는 {{ config.emptySubject }} 없습니다.
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </div>
  </div>
</template>
