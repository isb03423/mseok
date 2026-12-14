<script setup>
import { computed, nextTick, ref } from 'vue'
import {
  Camera, CircleCheck, ClipboardList, Droplet, FileText, Gauge, Info, Maximize,
  Minimize, Settings, Thermometer, TriangleAlert, Video, X,
} from 'lucide-vue-next'
import cameraImage from '../assets/images/hub-camera-demo.png'
import { HUB_EQUIPMENT, HUB_EQUIPMENT_ALERTS, HUB_EQUIPMENT_STATES, HUB_SENSOR_SERIES } from '../api/hubEquipmentMonitoringDemo.js'
import HubEquipmentTrendChart from '../components/HubEquipmentTrendChart.vue'

const props = defineProps({
  equipment: { type: Array, default: () => HUB_EQUIPMENT },
  series: { type: Array, default: () => HUB_SENSOR_SERIES },
  alerts: { type: Array, default: () => HUB_EQUIPMENT_ALERTS },
})
const sensorIcons = { temperature: Thermometer, pressure: Gauge, level: ClipboardList, flow: Droplet }
const expandedCamera = ref(false)
const cameraToggle = ref(null)
const showAllAlerts = ref(false)
const selectedId = ref('')
const detailTitle = ref(null)

// 카드의 설비 수와 비율은 공유하는 설비 배열에서 계산합니다.
const totals = computed(() => {
  const count = (status) => props.equipment.filter((row) => row.status === status).length
  const rate = (value) => props.equipment.length ? (value / props.equipment.length * 100).toFixed(1) + '%' : '0.0%'
  return [
    { title: '전체 설비', count: props.equipment.length, icon: Settings },
    { title: '정상 운영', count: count('normal'), rate: rate(count('normal')), icon: CircleCheck, tone: 'normal' },
    { title: '주의', count: count('warning'), rate: rate(count('warning')), icon: TriangleAlert, tone: 'inspection' },
    { title: '이상', count: count('fault'), rate: rate(count('fault')), icon: TriangleAlert, tone: 'stopped' },
  ]
})
const charts = computed(() => props.series.filter((sensor) => sensor.title))
const selected = computed(() => props.equipment.find((row) => row.id === selectedId.value))
const shownAlerts = computed(() => showAllAlerts.value ? props.alerts : props.alerts.slice(0, 3))
const metrics = [
  { key: 'temp', label: '온도', unit: '°C', decimals: 1 },
  { key: 'pressure', label: '압력', unit: 'MPa', decimals: 2 },
  { key: 'level', label: '약제 잔량', unit: '%', decimals: 0 },
  { key: 'flow', label: '유량', unit: 'L/min', decimals: 1 },
]
const metricValue = (value, decimals) => value == null ? '–' : value.toFixed(decimals)

async function toggleCamera() {
  expandedCamera.value = !expandedCamera.value
  await nextTick()
  cameraToggle.value?.focus()
}

function closeCamera(event) {
  if (!expandedCamera.value) return
  event.stopPropagation()
  toggleCamera()
}

// 표의 상세 버튼과 알림에서 같은 설비 상세를 엽니다. 키보드 포커스도 상세 제목으로 옮깁니다.
async function showEquipment(id) {
  selectedId.value = id
  await nextTick()
  detailTitle.value?.focus()
}
</script>

<template>
  <div class="vehicle-register hub-equipment">
    <p class="overview-intro">거점소독시설의 소독설비 상태와 주요 센서 값을 확인하고, 이상 여부를 관리합니다.</p>

    <div class="vehicle-register__summary facility-overview__summary" aria-label="소독설비 운영 집계">
      <article v-for="item in totals" :key="item.title" class="vehicle-register__card facility-overview__stat"
        :class="item.tone ? 'facility-tone--' + item.tone : 'facility-tone--normal'">
        <div><h2>{{ item.title }}</h2><p><strong>{{ item.count }}</strong> 대 <small v-if="item.rate">({{ item.rate }})</small></p></div>
        <div class="facility-overview__symbol"><span class="vehicle-register__mark"><component :is="item.icon" aria-hidden="true" /></span></div>
      </article>
    </div>

    <div class="hub-equipment__top">
      <section class="vehicle-register__card">
        <header class="gps-panel__header"><h2><Video aria-hidden="true" />소독설비 영상 <small>Camera 01 · 시연</small></h2></header>
        <!-- 실제 CCTV가 연결되기 전에는 공통 시연 사진을 사용합니다. 저장 버튼은 해당 사진을 내려받습니다. -->
        <div class="hub-plate__camera hub-equipment__camera" :class="{ 'hub-plate__camera--expanded': expandedCamera }" @keydown.esc="closeCamera">
          <div class="hub-plate__camera-frame"><img :src="cameraImage" alt="설비에서 분무소독을 받는 시연 차량" /></div>
          <div class="hub-plate__camera-actions">
            <button ref="cameraToggle" type="button" :aria-label="expandedCamera ? '설비 영상 크게 보기 닫기' : '설비 영상 크게 보기'"
              :aria-expanded="expandedCamera" @click="toggleCamera"><component :is="expandedCamera ? Minimize : Maximize" aria-hidden="true" /></button>
            <a :href="cameraImage" download="소독설비-시연.png" aria-label="설비 시연 이미지 저장"><Camera aria-hidden="true" /></a>
          </div>
        </div>
      </section>

      <section class="vehicle-register__card">
        <header class="gps-panel__header"><h2><Settings aria-hidden="true" />주요 센서 현황</h2></header>
        <div class="hub-equipment__sensors">
          <article v-for="sensor in series" :key="sensor.id" class="vehicle-register__card hub-equipment__sensor">
            <component :is="sensorIcons[sensor.id]" aria-hidden="true" />
            <div><h3>{{ sensor.label }}</h3><p><strong>{{ metricValue(sensor.values.at(-1), sensor.decimals) }}</strong> {{ sensor.unit }}</p>
              <small>{{ sensor.threshold }}</small>
            </div>
            <span class="facility-overview__badge facility-tone--normal">정상</span>
          </article>
        </div>
      </section>

      <section class="vehicle-register__card hub-equipment__alerts">
        <header class="gps-panel__header">
          <h2><TriangleAlert aria-hidden="true" />이상 알림 <small>({{ alerts.length }}건)</small></h2>
          <button class="gps-panel__button" type="button" :aria-expanded="showAllAlerts" aria-controls="equipment-alerts" @click="showAllAlerts = !showAllAlerts">
            {{ showAllAlerts ? '접기' : '전체보기' }}
          </button>
        </header>
        <!-- 전체보기에서는 모든 알림과 각각의 관련 설비 이동 버튼을 함께 보여 줍니다. -->
        <ul id="equipment-alerts">
          <li v-for="alert in shownAlerts" :key="alert.id">
            <component :is="alert.severity === 'warning' ? TriangleAlert : Info" aria-hidden="true"
              :class="alert.severity === 'warning' ? 'facility-tone--inspection' : 'equipment-alert--info'" />
            <div><strong>{{ alert.title }}</strong><p>{{ alert.description }}</p>
              <button v-if="showAllAlerts" class="hub-plate__detail-button" type="button" @click="showEquipment(alert.equipmentId)">관련 설비 보기</button>
            </div>
            <time>{{ alert.time }}</time>
          </li>
        </ul>
      </section>
    </div>

    <section class="vehicle-register__card vehicle-register__results" aria-labelledby="equipment-list-title">
      <header class="vehicle-register__results-header"><h2 id="equipment-list-title"><ClipboardList aria-hidden="true" />소독설비별 상태</h2></header>
      <div class="vehicle-register__table">
        <table aria-label="소독설비별 상태">
          <thead><tr><th scope="col">번호</th><th scope="col">설비명</th><th scope="col">운영 상태</th>
            <th v-for="metric in metrics" :key="metric.key" scope="col">{{ metric.label }}({{ metric.unit }})</th>
            <th scope="col">가동시간</th><th scope="col">상세</th></tr></thead>
          <tbody><tr v-for="(row, index) in equipment" :key="row.id" :class="{ 'hub-equipment__selected': selectedId === row.id }">
            <td>{{ index + 1 }}</td><th scope="row">{{ row.name }}</th>
            <td><span class="facility-overview__badge" :class="'facility-tone--' + HUB_EQUIPMENT_STATES[row.status].tone">{{ HUB_EQUIPMENT_STATES[row.status].label }}</span></td>
            <td v-for="metric in metrics" :key="metric.key"><span :class="{ 'hub-equipment__sensor-warning': metric.key === 'pressure' && row.status === 'warning' }">{{ metricValue(row[metric.key], metric.decimals) }}</span></td>
            <td>{{ row.runtime }}</td>
            <td><button type="button" class="hub-plate__detail-button" :aria-label="row.name + ' 상세'" :aria-pressed="selectedId === row.id" @click="showEquipment(row.id)"><FileText aria-hidden="true" />상세</button></td>
          </tr></tbody>
        </table>
      </div>
    </section>

    <section v-if="selected" class="vehicle-register__card hub-equipment__detail" aria-labelledby="equipment-detail-title">
      <header class="gps-panel__header">
        <h2 id="equipment-detail-title" ref="detailTitle" tabindex="-1">{{ selected.name }} 상세</h2>
        <button type="button" class="gps-panel__button" aria-label="설비 상세 닫기" @click="selectedId = ''"><X aria-hidden="true" /></button>
      </header>
      <p>{{ selected.note ?? '현재 시연 데이터에서 정상 운영 중입니다.' }}</p>
      <dl>
        <div v-for="metric in metrics" :key="metric.key"><dt>{{ metric.label }}</dt>
          <dd>{{ metricValue(selected[metric.key], metric.decimals) }}{{ selected[metric.key] == null ? '' : ' ' + metric.unit }}</dd>
        </div>
      </dl>
    </section>

    <!-- 각 차트는 센서 자료만 바꿔 같은 컴포넌트를 반복 사용합니다. -->
    <div class="hub-equipment__charts">
      <HubEquipmentTrendChart v-for="sensor in charts" :key="sensor.id" :series="sensor" :icon="sensorIcons[sensor.id]" />
    </div>
  </div>
</template>
