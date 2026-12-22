<script setup>
import { computed, nextTick, ref } from 'vue'
import {
  Camera, CircleCheck, ClipboardList, Droplet, FileText, Gauge, Info, Maximize,
  Minimize, Settings, Thermometer, TriangleAlert, Video, X,
} from 'lucide-vue-next'
import cameraImage from '../assets/images/hub-camera-demo.png'
import { HUB_EQUIPMENT, HUB_EQUIPMENT_ALERTS, HUB_EQUIPMENT_STATES, HUB_SENSOR_SERIES } from '../api/hubEquipmentMonitoringDemo.js'
import HubEquipmentTrendChart from '../components/HubEquipmentTrendChart.vue'
import { isDemoMode } from '../api/client.js'
import { displayDateTime, getData, timePart } from '../api/operations.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import { ElTableColumn } from 'element-plus'
import ApiQueryStatus from '../components/ApiQueryStatus.vue'
import AppDataTable from '../components/AppDataTable.vue'
import { showToast } from '../utils/feedback.js';
import HubCameraStream from '../components/HubCameraStream.vue'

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
const demoMode = isDemoMode()
const states = { ...HUB_EQUIPMENT_STATES, unknown: { label: '미수신', tone: 'inspection' }, stopped: { label: '정지', tone: 'stopped' } }
const monitoring = useApiQuery(() => !demoMode, (_, signal) => getData('/hub/equipments/monitoring', {}, signal))
const equipment = computed(() => demoMode ? props.equipment : monitoring.data.value?.equipments.map((item) => ({
  id: item.equipmentId, name: item.name, temp: item.waterTempC, pressure: item.sprayPressureMpa,
  level: item.chemicalRemainPct, flow: item.sprayFlowLpm,
  status: ({ NORMAL: 'normal', WARNING: 'warning', FAULT: 'fault', STOPPED: 'stopped' })[item.currentStatus] ?? 'unknown',
  runtime: item.operatingHours == null ? '—' : item.operatingHours + '시간',
  note: '최종 수신 ' + displayDateTime(item.measuredAt),
})) ?? [])
const alerts = computed(() => demoMode ? props.alerts : monitoring.data.value?.recentAlerts.map((item) => ({
  id: item.notificationId, title: item.title, description: item.message,
  equipmentId: item.targetId, severity: item.severity?.toLowerCase(), time: timePart(item.createdAt),
})) ?? [])
const sensorFields = [
  ['waterTempC', 'temperatureMinC', 'TEMP'], ['sprayPressureMpa', 'pressureMinMpa', 'PRESSURE'],
  ['chemicalRemainPct', 'chemicalMinPct', 'CHEMICAL'], ['sprayFlowLpm', 'flowMinLpm', 'FLOW'],
]
const series = computed(() => {
  if (demoMode) return props.series
  const sensors = monitoring.data.value?.realtimeSensors
  if (!sensors) return []
  return HUB_SENSOR_SERIES.map((spec, index) => {
    const [key, threshold] = sensorFields[index]
    const value = sensors[key]
    const minimum = sensors.thresholds[threshold]
    return {
      ...spec, values: [value], threshold: minimum == null ? '' : '하한 ' + minimum + ' ' + spec.unit,
      state: value == null ? '미수신' : minimum != null && value < minimum ? '하한 미달' : '수신',
    }
  })
})

// 선택한 설비의 센서 이력을 각각 조회합니다. 서로 다른 설비의 최신값을 잇지 않습니다.
const telemetry = useApiQuery(() => !demoMode && selectedId.value, async (id, signal) => {
  const now = Date.now()
  const params = {
    from: new Date(now - 24 * 60 * 60 * 1000).toISOString(), to: new Date(now).toISOString(), interval: '1h',
  }
  return Promise.all(HUB_SENSOR_SERIES.filter((sensor) => sensor.title).map(async (sensor, index) => {
    const result = await getData('/hub/equipments/' + id + '/telemetry', { ...params, metric: sensorFields[index][2] }, signal)
    const points = result.series.filter((item) => item.value != null)
    return {
      ...sensor, values: points.map((item) => item.value), timestamps: points.map((item) => item.timestamp),
      title: sensor.label + ' · 최근 24시간',
    }
  }))
})

// 카드의 설비 수와 비율은 공유하는 설비 배열에서 계산합니다.
const totals = computed(() => {
  // 로딩 중에도 상단 소독설비 운영 집계 카드 4개를 표시해 화면 높이를 유지합니다.
  if (!demoMode && !monitoring.data.value) {
    return [
      { title: '전체 설비', count: '—', icon: Settings },
      { title: '정상 운영', count: '—', rate: '', icon: CircleCheck, tone: 'normal' },
      { title: '주의', count: '—', rate: '', icon: TriangleAlert, tone: 'inspection' },
      { title: '이상', count: '—', rate: '', icon: TriangleAlert, tone: 'stopped' },
    ]
  }
  const count = (status) => equipment.value.filter((row) => row.status === status).length
  const rate = (value) => equipment.value.length ? (value / equipment.value.length * 100).toFixed(1) + '%' : '0.0%'
  return [
    { title: '전체 설비', count: equipment.value.length, icon: Settings },
    { title: '정상 운영', count: count('normal'), rate: rate(count('normal')), icon: CircleCheck, tone: 'normal' },
    { title: '주의', count: count('warning'), rate: rate(count('warning')), icon: TriangleAlert, tone: 'inspection' },
    { title: '이상', count: count('fault'), rate: rate(count('fault')), icon: TriangleAlert, tone: 'stopped' },
  ]
})
const charts = computed(() => demoMode ? series.value.filter((sensor) => sensor.title) : telemetry.data.value ?? [])
const selected = computed(() => equipment.value.find((row) => row.id === selectedId.value))
const shownAlerts = computed(() => showAllAlerts.value ? alerts.value : alerts.value.slice(0, 3))
const metrics = [
  { key: 'temp', label: '온도', unit: '°C', decimals: 1 },
  { key: 'pressure', label: '압력', unit: 'MPa', decimals: 2 },
  { key: 'level', label: '약제 잔량', unit: '%', decimals: 0 },
  { key: 'flow', label: '유량', unit: 'L/min', decimals: 1 },
]
const metricValue = (value, decimals) => (value == null ? '–' : value.toFixed(decimals));

// 실시간 센서 하한 기준이 있을 때는 해당 항목이 기준에 못 미칠 때, 없으면 압력 주의 상태를 강조합니다.
function isMetricWarning(row, metricKey) {
    const value = row[metricKey];
    if (value == null) return false;
    const thresholdKeys = {
        temp: 'temperatureMinC',
        pressure: 'pressureMinMpa',
        level: 'chemicalMinPct',
        flow: 'flowMinLpm',
    };
    const min = monitoring.data.value?.realtimeSensors?.thresholds?.[thresholdKeys[metricKey]];
    if (min != null) return value < min;
    return metricKey === 'pressure' && ['warning', 'fault'].includes(row.status);
}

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
    <ApiQueryStatus :pending="monitoring.pending.value" :error="monitoring.error.value" @retry="monitoring.retry" />

    <div class="vehicle-register__summary facility-overview__summary" aria-label="소독설비 운영 집계">
      <article v-for="item in totals" :key="item.title" class="vehicle-register__card facility-overview__stat"
        :class="item.tone ? 'facility-tone--' + item.tone : 'facility-tone--normal'">
        <div><h2>{{ item.title }}</h2><p><strong>{{ item.count }}</strong> 대 <small v-if="item.rate">({{ item.rate }})</small></p></div>
        <div class="facility-overview__symbol"><span class="vehicle-register__mark"><component :is="item.icon" aria-hidden="true" /></span></div>
      </article>
    </div>

    <div class="hub-equipment__top">
      <section class="vehicle-register__card">
        <header class="gps-panel__header"><h2><Video aria-hidden="true" />소독설비 영상 <small v-if="demoMode">Camera 01 · 시연</small></h2></header>
        <!-- 시연 사진은 브라우저가 파일로 내려받고 공통 토스트로 시작을 알립니다. -->
        <div class="hub-plate__camera hub-equipment__camera" :class="{ 'hub-plate__camera--expanded': expandedCamera }" @keydown.esc="closeCamera">
          <div v-if="demoMode" class="hub-plate__camera-frame"><img :src="cameraImage" alt="설비에서 분무소독을 받는 시연 차량" /></div>
          <HubCameraStream v-else class="hub-plate__camera-frame" />
          <div class="hub-plate__camera-actions">
            <button ref="cameraToggle" type="button" :aria-label="expandedCamera ? '설비 영상 크게 보기 닫기' : '설비 영상 크게 보기'"
              :aria-expanded="expandedCamera" @click="toggleCamera"><component :is="expandedCamera ? Minimize : Maximize" aria-hidden="true" /></button>
            <a v-if="demoMode" :href="cameraImage" download="소독설비-시연.png" aria-label="설비 시연 이미지 저장"
              @click="showToast('시연 화면 이미지를 내려받습니다.', 'info')"><Camera aria-hidden="true" /></a>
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
            <span class="facility-overview__badge" :class="sensor.state === '하한 미달' ? 'facility-tone--inspection' : 'facility-tone--normal'">{{ sensor.state ?? '정상' }}</span>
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
      <div class="app-grid-body vehicle-register__table">
        <AppDataTable
          :data="equipment"
          row-key="id"
          :current-row-key="selectedId"
          aria-label="소독설비별 상태"
          empty-text="표시할 소독설비가 없습니다."
          :row-class-name="({ row }) => (selectedId === row.id ? 'hub-equipment__selected is-selected' : '')"
          clickable
          @row-click="(row) => showEquipment(row.id)"
        >
          <ElTableColumn label="번호" width="60">
            <template #default="{ $index }">{{ $index + 1 }}</template>
          </ElTableColumn>
          <ElTableColumn prop="name" label="설비명" min-width="135" />
          <ElTableColumn label="운영 상태" width="100">
            <template #default="{ row }">
              <span class="facility-overview__badge" :class="'facility-tone--' + states[row.status].tone">{{
                states[row.status].label
              }}</span>
            </template>
          </ElTableColumn>
          <ElTableColumn v-for="metric in metrics" :key="metric.key" :label="`${metric.label}(${metric.unit})`" min-width="115">
            <template #default="{ row }">
              <span :class="{ 'hub-equipment__sensor-warning': isMetricWarning(row, metric.key) }">{{
                metricValue(row[metric.key], metric.decimals)
              }}</span>
            </template>
          </ElTableColumn>
          <ElTableColumn prop="runtime" label="가동시간" width="100" />
          <ElTableColumn label="상세" width="90">
            <template #default="{ row }">
              <button
                type="button"
                class="hub-plate__detail-button"
                :aria-label="row.name + ' 상세'"
                :aria-pressed="selectedId === row.id"
                @click.stop="showEquipment(row.id)"
              >
                <FileText aria-hidden="true" />상세
              </button>
            </template>
          </ElTableColumn>
        </AppDataTable>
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
    <ApiQueryStatus :pending="telemetry.pending.value" :error="telemetry.error.value" @retry="telemetry.retry" />
    <div class="hub-equipment__charts">
      <HubEquipmentTrendChart v-for="sensor in charts" :key="sensor.id" :series="sensor" :icon="sensorIcons[sensor.id]" />
    </div>
  </div>
</template>
