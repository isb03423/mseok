<!-- 거점소독시설관리자의 방역미이행 탐지 화면 -->

<script setup>
import { computed, defineAsyncComponent, nextTick, ref } from 'vue'
import {
  CarFront,
  CircleCheck,
  ClipboardList,
  Droplets,
  FileText,
  FlaskConical,
  History,
  Maximize,
  Minimize,
  Radio,
  Settings,
  Timer,
  TriangleAlert,
} from 'lucide-vue-next'
import cameraImage from '../assets/images/hub-camera-demo.png'
import {
  createHubDetections,
  HUB_DETECTION_DAYS,
  HUB_DETECTION_STATES,
  HUB_FACILITY_EQUIPMENT,
  HUB_NORMAL_VEHICLES,
  HUB_RECENT_DETECTIONS,
} from '../api/hubDetectionDemo.js'

const props = defineProps({ actor: { type: String, required: true } })
const detections = ref(createHubDetections())
const selectedId = ref(detections.value[0].id)
const selected = computed(() => detections.value.find((item) => item.id === selectedId.value))
const equipmentIcons = [CarFront, Droplets, Radio, FlaskConical]
const enlarged = ref(false)
const expandButton = ref(null)
const showVisits = ref(false)
const showActionForm = ref(false)
const actionType = ref('')
const actionMemo = ref('')
const message = ref('')

// 요약 카드의 상태 건수와 비율은 현재 시연 목록을 함께 사용해 조치 후에도 일치하게 합니다.
const statusCounts = computed(() => {
  const count = (status) => detections.value.filter((item) => item.status === status).length
  return {
    normal: HUB_NORMAL_VEHICLES + count('resolved'),
    suspected: count('suspected'),
    review: count('review'),
  }
})
const rate = (value) =>
  ((value / (HUB_NORMAL_VEHICLES + detections.value.length)) * 100).toFixed(1) + '%'
const summary = computed(() => [
  { label: '실시간 진입 차량', count: detections.value.length, icon: CarFront, tone: 'normal' },
  {
    label: '정상 이행',
    count: statusCounts.value.normal,
    rate: rate(statusCounts.value.normal),
    icon: CircleCheck,
    tone: 'normal',
  },
  {
    label: '미이행 의심',
    count: statusCounts.value.suspected,
    rate: rate(statusCounts.value.suspected),
    icon: TriangleAlert,
    tone: 'stopped',
  },
  {
    label: '확인 필요(기준 미달)',
    count: statusCounts.value.review,
    rate: rate(statusCounts.value.review),
    icon: TriangleAlert,
    tone: 'inspection',
  },
])
const DetectionBarChart = defineAsyncComponent(() => import('../components/ConsoleChart.vue'))

const trend = computed(() => [
  ...HUB_DETECTION_DAYS,
  { label: '12/10', count: detections.value.length },
])
const scaleMax = computed(() =>
  Math.max(2, Math.ceil((Math.max(...trend.value.map((item) => item.count)) + 1) / 2) * 2),
)
// 오늘 탐지 건수를 갱신하면 마지막 막대의 높이와 숫자가 함께 바뀝니다.
const chartOption = computed(() => ({
  animation: false,
  textStyle: { color: 'var(--auth-label)', fontSize: 11 },
  grid: { left: 24, right: 6, top: 16, bottom: 20 },
  tooltip: { trigger: 'axis', confine: true },
  xAxis: {
    type: 'category',
    data: trend.value.map(({ label }) => label),
    axisLabel: { interval: 0 },
    axisTick: { show: false },
  },
  yAxis: {
    type: 'value',
    max: scaleMax.value,
    minInterval: 1,
    splitLine: { lineStyle: { color: 'var(--vehicle-border)' } },
  },
  series: [
    {
      type: 'bar',
      data: trend.value.map(({ count }, index) => ({
        value: count,
        itemStyle: {
          color: index === trend.value.length - 1 ? 'var(--status-normal)' : 'var(--chart-1)',
        },
      })),
      itemStyle: { borderRadius: [4, 4, 0, 0] },
      label: { show: true, position: 'top', color: 'var(--auth-label)', fontWeight: 700 },
    },
  ],
}))

function selectDetection(id) {
  selectedId.value = id
  showVisits.value = false
  closeActionForm()
  message.value = ''
}

async function toggleCamera() {
  enlarged.value = !enlarged.value
  await nextTick()
  expandButton.value?.focus()
}

function closeCamera(event) {
  if (!enlarged.value) return
  event.stopPropagation()
  toggleCamera()
}

function closeActionForm() {
  showActionForm.value = false
  actionType.value = ''
  actionMemo.value = ''
}

const koreaTime = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
})

// 조치는 화면의 시연 기록에만 저장합니다. 완료를 선택하면 상태도 함께 바뀝니다.
function saveAction() {
  if (!actionType.value || !actionMemo.value.trim() || !selected.value) return
  const row = selected.value
  row.actions.unshift({
    time: koreaTime.format(new Date()).replaceAll('-', '.'),
    detail: actionType.value + ' · ' + actionMemo.value.trim(),
    actor: props.actor,
  })
  // 출입 제한은 의심 상태를 그대로 두고 제한 조치만 기록합니다.
  if (actionType.value === '확인 완료') row.status = 'resolved'
  else if (actionType.value === '확인 진행') row.status = 'review'
  closeActionForm()
  message.value = '시연용 조치 이력을 등록했습니다.'
}
</script>

<template>
  <div class="vehicle-register hub-detections">
    <p class="overview-intro">
      차량의 소독 미실시, 소독 기준 미달 등 방역 미이행이 의심되는 대상을 탐지하고 관리합니다.
    </p>
    <div
      class="vehicle-register__summary facility-overview__summary hub-detections__summary"
      aria-label="거점 방역 탐지 집계"
    >
      <article
        v-for="card in summary"
        :key="card.label"
        class="vehicle-register__card facility-overview__stat"
        :class="'facility-tone--' + card.tone"
      >
        <div>
          <h2>{{ card.label }}</h2>
          <p>
            <strong>{{ card.count }}</strong> 대 <small v-if="card.rate">({{ card.rate }})</small>
          </p>
        </div>
        <div class="facility-overview__symbol">
          <span class="vehicle-register__mark"
            ><component :is="card.icon" aria-hidden="true"
          /></span>
        </div>
      </article>
      <article class="vehicle-register__card facility-overview__stat facility-tone--normal">
        <div>
          <h2>시설 운영 상태</h2>
          <p><span class="facility-overview__badge facility-tone--normal">정상 운영</span></p>
        </div>
        <div class="facility-overview__symbol">
          <span class="vehicle-register__mark"><Settings aria-hidden="true" /></span>
        </div>
      </article>
    </div>

    <div class="hub-detections__body">
      <div class="hub-detections__left">
        <section class="vehicle-register__card" aria-labelledby="hub-detection-monitor">
          <header class="gps-panel__header">
            <h2 id="hub-detection-monitor">
              <Timer aria-hidden="true" />실시간 차량·시설 모니터링
            </h2>
          </header>
          <div class="hub-detections__monitor">
            <!-- 실제 CCTV가 연결되기 전에는 기존 시연용 장면을 사용합니다. 상세에서 과거 차량을 골라도 영상은 바뀌지 않습니다. -->
            <div
              class="hub-plate__camera hub-detections__camera"
              :class="{ 'hub-plate__camera--expanded': enlarged }"
              @keydown.esc="closeCamera"
            >
              <div class="hub-plate__camera-frame">
                <img :src="cameraImage" alt="소독시설에 진입하는 시연용 화물차" />
                <span class="hub-plate__camera-plate">{{ detections[0].plate }}</span>
              </div>
              <span class="hub-plate__camera-label"
                ><span aria-hidden="true"></span> 시연 영상 <b>|</b> Camera 01</span
              >
              <div class="hub-plate__camera-actions">
                <button
                  ref="expandButton"
                  type="button"
                  :aria-label="enlarged ? '탐지 영상 크게 보기 닫기' : '탐지 영상 크게 보기'"
                  :aria-expanded="enlarged"
                  @click="toggleCamera"
                >
                  <component :is="enlarged ? Minimize : Maximize" aria-hidden="true" />
                </button>
              </div>
            </div>
            <section class="hub-detections__equipment" aria-label="시설 상태">
              <h3>
                시설 상태 <span class="facility-overview__badge facility-tone--normal">정상</span>
              </h3>
              <ul>
                <li v-for="(name, index) in HUB_FACILITY_EQUIPMENT" :key="name">
                  <component :is="equipmentIcons[index]" aria-hidden="true" /><span>{{
                    name
                  }}</span>
                  <span class="facility-overview__badge facility-tone--normal">정상</span>
                </li>
                <li>
                  <Settings aria-hidden="true" /><span>전체 가동 상태</span
                  ><span class="facility-overview__badge facility-tone--normal">정상 운영</span>
                </li>
              </ul>
            </section>
          </div>
        </section>

        <section
          class="vehicle-register__card vehicle-register__results"
          aria-labelledby="hub-detection-list"
        >
          <header class="vehicle-register__results-header">
            <h2 id="hub-detection-list">
              <TriangleAlert aria-hidden="true" />미이행 의심 대상 목록
              <span>({{ detections.length }}건)</span>
            </h2>
          </header>
          <div class="vehicle-register__table">
            <table aria-label="미이행 의심 대상 목록">
              <thead>
                <tr>
                  <th scope="col">번호</th>
                  <th scope="col">탐지 일시</th>
                  <th scope="col">차량번호</th>
                  <th scope="col">차량 유형</th>
                  <th scope="col">의심 유형</th>
                  <th scope="col">상태</th>
                  <th scope="col">조치</th>
                </tr>
              </thead>
              <tbody>
                <tr
                  v-for="(item, index) in detections"
                  :key="item.id"
                  :class="{ 'hub-detections__selected': selectedId === item.id }"
                >
                  <td>{{ index + 1 }}</td>
                  <td>{{ item.time }}</td>
                  <th scope="row">{{ item.plate }}</th>
                  <td>{{ item.kind }}</td>
                  <td>{{ item.reason }}</td>
                  <td>
                    <span
                      class="facility-overview__badge"
                      :class="'facility-tone--' + HUB_DETECTION_STATES[item.status].tone"
                      >{{ HUB_DETECTION_STATES[item.status].label }}</span
                    >
                  </td>
                  <td>
                    <button
                      class="hub-plate__detail-button"
                      type="button"
                      :aria-label="item.plate + ' 탐지 상세'"
                      :aria-pressed="selectedId === item.id"
                      @click="selectDetection(item.id)"
                    >
                      상세
                    </button>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>

        <div class="hub-detections__bottom">
          <section class="vehicle-register__card vehicle-register__results">
            <header class="vehicle-register__results-header">
              <h2><FileText aria-hidden="true" />최근 탐지 기록 <span>(최근 7일)</span></h2>
            </header>
            <div class="vehicle-register__table">
              <table aria-label="최근 탐지 기록">
                <thead>
                  <tr>
                    <th scope="col">번호</th>
                    <th scope="col">탐지 일시</th>
                    <th scope="col">차량번호</th>
                    <th scope="col">의심 유형</th>
                    <th scope="col">처리 결과</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="(item, index) in HUB_RECENT_DETECTIONS" :key="item.plate">
                    <td>{{ index + 1 }}</td>
                    <td>{{ item.date }}</td>
                    <th scope="row">{{ item.plate }}</th>
                    <td>{{ item.reason }}</td>
                    <td>
                      <span
                        class="facility-overview__badge"
                        :class="'facility-tone--' + item.tone"
                        >{{ item.result }}</span
                      >
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
          </section>
          <section class="vehicle-register__card vehicle-register__results">
            <header class="vehicle-register__results-header">
              <h2><History aria-hidden="true" />일자별 미이행 탐지 추이</h2>
            </header>
            <DetectionBarChart
              class="hub-detections__chart"
              :option="chartOption"
              :aria-label="trend.map(({ label, count }) => label + ' ' + count + '건').join(', ')"
            />
          </section>
        </div>
      </div>

      <!-- 상세, 차량 이력, 조치 양식은 모두 사용자가 선택한 한 건에 연결됩니다. -->
      <section
        v-if="selected"
        class="vehicle-register__card hub-detections__detail"
        aria-labelledby="hub-detection-detail"
      >
        <header class="gps-panel__header">
          <h2 id="hub-detection-detail"><ClipboardList aria-hidden="true" />상세 확인</h2>
        </header>
        <div class="hub-detections__identity">
          <strong class="hub-plate__number">{{ selected.plate }}</strong>
          <span
            class="facility-overview__badge"
            :class="'facility-tone--' + HUB_DETECTION_STATES[selected.status].tone"
            >{{ HUB_DETECTION_STATES[selected.status].label }}</span
          >
        </div>
        <dl class="violation-detail hub-detections__properties">
          <div>
            <dt>차량 구분</dt>
            <dd>축산관계차량</dd>
          </div>
          <div>
            <dt>차량 유형</dt>
            <dd>{{ selected.kind }}</dd>
          </div>
          <div>
            <dt>등록 여부</dt>
            <dd>
              <span class="facility-overview__badge facility-tone--normal">{{
                selected.registered ? '등록됨' : '미등록'
              }}</span>
            </dd>
          </div>
          <div>
            <dt>최근 소독 이력</dt>
            <dd>{{ selected.lastDisinfection }}</dd>
          </div>
          <div>
            <dt>소독필증</dt>
            <dd>
              <span class="facility-overview__badge facility-tone--stopped">{{
                selected.certificate
              }}</span>
            </dd>
          </div>
        </dl>
        <section class="hub-detections__reason">
          <h3><History aria-hidden="true" />탐지 사유</h3>
          <p><TriangleAlert aria-hidden="true" />{{ selected.explanation }}</p>
        </section>
        <section class="hub-detections__actions-log">
          <h3><ClipboardList aria-hidden="true" />조치 이력</h3>
          <div class="vehicle-register__table">
            <table aria-label="조치 이력">
              <thead>
                <tr>
                  <th scope="col">일시</th>
                  <th scope="col">조치 내용</th>
                  <th scope="col">처리자</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="(action, index) in selected.actions" :key="index">
                  <td>{{ action.time }}</td>
                  <td>{{ action.detail }}</td>
                  <td>{{ action.actor }}</td>
                </tr>
                <tr v-if="!selected.actions.length">
                  <td>–</td>
                  <td>–</td>
                  <td>–</td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>
        <section v-if="showVisits" id="hub-detection-visits" class="hub-detections__visits">
          <h3>차량 이력</h3>
          <ul>
            <li v-for="visit in selected.visits" :key="visit.time">
              <time>{{ visit.time }}</time> {{ visit.detail }}
            </li>
          </ul>
        </section>
        <form
          v-if="showActionForm"
          id="hub-detection-action"
          class="hub-detections__form"
          @submit.prevent="saveAction"
        >
          <h3>조치 등록</h3>
          <label
            >조치 유형<select v-model="actionType" required>
              <option value="" disabled>유형 선택</option>
              <option>확인 진행</option>
              <option>확인 완료</option>
              <option>출입 제한</option>
            </select></label
          >
          <label
            >조치 내용<input
              v-model.trim="actionMemo"
              required
              maxlength="120"
              placeholder="조치 내용을 입력하세요."
          /></label>
          <div class="hub-detections__buttons">
            <button type="button" class="hub-issue__secondary" @click="closeActionForm">취소</button
            ><button class="hub-issue__primary" type="submit">등록</button>
          </div>
        </form>
        <p v-if="message" class="hub-issue__message" role="status">{{ message }}</p>
        <div class="hub-detections__buttons hub-detections__detail-footer">
          <button
            class="hub-issue__secondary"
            type="button"
            :aria-expanded="showVisits"
            :aria-controls="showVisits ? 'hub-detection-visits' : undefined"
            @click="showVisits = !showVisits"
          >
            차량 이력 조회
          </button>
          <button
            class="hub-issue__primary"
            type="button"
            :aria-expanded="showActionForm"
            :aria-controls="showActionForm ? 'hub-detection-action' : undefined"
            @click="showActionForm ? closeActionForm() : (showActionForm = true)"
          >
            조치 등록
          </button>
        </div>
      </section>
    </div>
  </div>
</template>
