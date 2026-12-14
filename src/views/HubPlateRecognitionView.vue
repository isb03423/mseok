<!-- 거점소독시설관리자의 번호판 자동인식 화면 -->

<script setup>
import { computed, nextTick, reactive, ref } from 'vue'
import {
  ArrowLeft,
  ArrowRight,
  Camera,
  CircleCheck,
  ClipboardList,
  List,
  LoaderCircle,
  Maximize,
  Minimize,
  Printer,
  ScanLine,
  TriangleAlert,
} from 'lucide-vue-next'
import cameraImage from '../assets/images/hub-camera-demo.png'
import DisinfectionCertificate from '../components/DisinfectionCertificate.vue'
import { demoCertificateExpiryDate } from '../api/hubCertificateIssueDemo.js'
import { HUB_PLATE_EVENTS, PLATE_STATUS } from '../api/hubPlateDemo.js'

const props = defineProps({ facility: { type: String, required: true } })
const REGION_OPTIONS = ['발생지', '위험지역', '관리지역', '기타']
const statusIcons = { complete: CircleCheck, processing: LoaderCircle, error: TriangleAlert }
const draft = reactive({ date: '2026-12-10', direction: '', status: '' })
const filters = ref({ ...draft })
const selectedId = ref(HUB_PLATE_EVENTS[0].id)
// 수동 입력과 지역 선택은 인식 기록마다 따로 보관합니다.
const inputsByEvent = reactive(Object.fromEntries(
  HUB_PLATE_EVENTS.map(({ id }) => [id, { plate: '', regions: [], otherRegion: '' }]),
))
const enlarged = ref(false)
const expandButton = ref(null)
const cameraPhoto = ref(null)
const cameraPlate = ref(null)
const captureStatus = ref('')

// 입력 중인 검색 조건과 적용 조건을 분리합니다. 조회할 때만 최근 기록을 다시 거릅니다.
const records = computed(() =>
  HUB_PLATE_EVENTS.filter(
    (item) =>
      (!filters.value.date || item.date === filters.value.date) &&
      (!filters.value.direction || item.direction === filters.value.direction) &&
      (!filters.value.status || item.status === filters.value.status),
  ),
)
const selected = computed(
  () => records.value.find((item) => item.id === selectedId.value) ?? records.value[0],
)
const canPrint = computed(() => selected.value?.status === 'complete')

const certificateInput = computed(() => inputsByEvent[selected.value?.id])
const plateNumber = computed(() => {
  const record = selected.value
  if (!record) return ''
  return record.status === 'error' ? certificateInput.value.plate.trim() : record.plate
})
const regionText = computed(() =>
  certificateInput.value?.regions
    .map((region) => region === '기타' ? certificateInput.value.otherRegion.trim() : region)
    .filter(Boolean).join(', ') || '미선택',
)
const dateText = (record) => record.date.replaceAll('-', '.') + ' ' + record.time

// 현재 선택된 인식 기록의 값을 공통 필증 표로 전달합니다.
const certificateDetails = computed(() => {
  const record = selected.value
  if (!record) return null
  const complete = record.status === 'complete'
  const time = record.time.slice(0, 5)
  const date = record.date.replaceAll('-', '.') + ' ' + time
  const expiry = demoCertificateExpiryDate(record.date).replaceAll('-', '.') + ' ' + time
  return {
    name: record.name || '확인 필요',
    phone: record.phone || '확인 필요',
    plate: plateNumber.value,
    purpose: record.kind,
    route: record.route || '확인 필요',
    facility: props.facility,
    treatment: complete ? '차량 내외부 분무소독, 차량운전자소독' : '확인 필요',
    date: record.status === 'error' ? '인식 시각 미확인' : dateText(record),
    completion: complete ? '완료' : '미완료',
    validity: record.certificate ? date + ' ~ ' + expiry + ' (7일)' : '발급 후 7일',
  }
})

function search() {
  filters.value = { ...draft }
  captureStatus.value = ''
}

async function toggleEnlarged() {
  enlarged.value = !enlarged.value
  await nextTick()
  expandButton.value?.focus()
}

function closeCamera(event) {
  if (!enlarged.value) return
  event.stopPropagation()
  toggleEnlarged()
}

// 캔버스에 미리보기와 선택 차량번호를 함께 그린 다음 PNG 파일로 저장합니다.
function captureImage() {
  const photo = cameraPhoto.value
  if (!photo?.naturalWidth || !selected.value || !cameraPlate.value) return
  const canvas = document.createElement('canvas')
  canvas.width = photo.naturalWidth
  canvas.height = photo.naturalHeight
  const context = canvas.getContext('2d')
  if (!context) return
  context.drawImage(photo, 0, 0)
  const size = Math.round(canvas.width * 0.055)
  context.font = `bold ${size}px sans-serif`
  context.textAlign = 'center'
  context.textBaseline = 'middle'
  const plate = plateNumber.value
  const width = context.measureText(plate).width + size
  // 번호판 오버레이에서 현재 모드의 배경과 글자색을 읽어 PNG에도 적용합니다.
  const plateStyle = getComputedStyle(cameraPlate.value)
  context.fillStyle = plateStyle.backgroundColor
  context.fillRect(canvas.width * 0.52 - width / 2, canvas.height * 0.695, width, size * 1.4)
  context.fillStyle = plateStyle.color
  context.fillText(plate, canvas.width * 0.52, canvas.height * 0.695 + size * 0.7)
  const link = document.createElement('a')
  link.download = '번호판-시연-' + selected.value.id + '.png'
  link.href = canvas.toDataURL('image/png')
  link.click()
  captureStatus.value = '시연 화면을 이미지로 저장했습니다.'
}

// 완료된 기록만 인쇄할 수 있습니다. 인쇄용 CSS는 소독필증 영역만 남깁니다.
function printCertificate() {
  if (canPrint.value) window.print()
}
</script>

<template>
  <div class="vehicle-register vehicle-register--fill-results hub-plate">
    <p class="overview-intro">
      거점소독시설 진출입 차량의 번호판을 인식하고, 소독 이력 및 필증을 관리합니다.
    </p>
    <div class="hub-plate__top">
      <!-- 카메라와 인식 결과를 왼쪽에 모으고, 오른쪽에는 필증 작성 영역을 배치합니다. -->
      <div class="hub-plate__capture">
        <!-- 실시간 장비에 연결하기 전에는 정지 이미지를 사용합니다. 번호판과 시각은 선택 기록을 따라 바뀝니다. -->
        <section
          class="vehicle-register__card hub-plate__camera"
          :class="{ 'hub-plate__camera--expanded': enlarged }"
          aria-label="번호판 인식 영상 미리보기"
          @keydown.esc="closeCamera"
        >
          <!-- 이미지와 번호판을 같은 프레임에 놓아 크게 보기에서도 번호판이 올바른 위치에 남도록 합니다. -->
          <div class="hub-plate__camera-frame">
            <img ref="cameraPhoto" :src="cameraImage" alt="소독시설 통로에 진입하는 시연용 화물차" />
            <div
              v-if="plateNumber"
              ref="cameraPlate"
              class="hub-plate__camera-plate"
              :class="{ 'hub-plate__camera-plate--error': !selected.registered }"
            >
              {{ plateNumber }}
            </div>
          </div>
          <div class="hub-plate__camera-label">
            <span aria-hidden="true"></span> 시연 영상 <b>|</b> Camera 01
          </div>
          <div class="hub-plate__camera-actions">
            <button
              ref="expandButton"
              type="button"
              :aria-label="enlarged ? '영상 크게 보기 닫기' : '영상 크게 보기'"
              :aria-expanded="enlarged"
              @click="toggleEnlarged"
            >
              <component :is="enlarged ? Minimize : Maximize" aria-hidden="true" />
            </button>
            <button
              type="button"
              aria-label="시연 이미지 저장"
              :disabled="!selected"
              @click="captureImage"
            >
              <Camera aria-hidden="true" />
            </button>
          </div>
          <time v-if="selected" class="hub-plate__camera-time"
            >{{ selected.date }} {{ selected.time }}</time
          >
        </section>

        <section
          class="vehicle-register__card hub-plate__result"
          aria-labelledby="plate-result-title"
        >
          <header class="gps-panel__header">
            <h2 id="plate-result-title"><ScanLine aria-hidden="true" />번호판 인식 결과</h2>
          </header>
          <div v-if="selected" class="hub-plate__result-body">
            <strong class="hub-plate__number">{{ plateNumber || '인식 실패' }}</strong>
            <dl class="hub-plate__result-meta">
              <div>
                <dt>차량 구분</dt>
                <dd>
                  <span class="hub-plate__tag hub-plate__tag--blue">{{
                    selected.registered ? '축산관계차량' : '확인 필요'
                  }}</span>
                </dd>
              </div>
              <div>
                <dt>등록 여부</dt>
                <dd>
                  <span
                    class="vehicle-register__badge"
                    :class="{ 'vehicle-register__badge--danger': !selected.registered }"
                    >{{ selected.registered ? '등록됨' : '미확인' }}</span
                  >
                </dd>
              </div>
            </dl>
          </div>
          <p v-else class="hub-plate__empty">선택할 수 있는 인식 결과가 없습니다.</p>
        </section>

      </div>
      <section
        class="vehicle-register__card hub-plate__certificate"
        aria-labelledby="plate-certificate-title"
      >
        <header class="gps-panel__header">
          <h2 id="plate-certificate-title">
            <ClipboardList aria-hidden="true" />소독필증 작성
          </h2>
          <button
            class="gps-panel__button hub-plate__print"
            type="button"
            :disabled="!canPrint"
            @click="printCertificate"
          >
            <Printer aria-hidden="true" />소독필증 출력
          </button>
        </header>
        <DisinfectionCertificate
          v-if="selected"
          class="hub-plate__paper"
          heading-tag="h3"
          :serial="selected.certificate || '미발급'"
          :details="certificateDetails"
          :notice="canPrint ? undefined : '소독 완료 기록을 확인할 수 없습니다.'"
        >
          <template #plate>
            <input
              v-if="selected.status === 'error'"
              v-model="certificateInput.plate"
              class="hub-plate__certificate-input"
              aria-label="차량번호 수동 입력"
              placeholder="차량번호를 입력해 주세요."
            />
            <template v-else>{{ plateNumber }}</template>
          </template>
          <template #region>
            <span class="hub-plate__print-only">{{ regionText }}</span>
            <!-- 선택한 소독지역은 현재 차량의 필증 표와 인쇄에 반영됩니다. -->
            <div class="hub-plate__region-field">
              <label v-for="region in REGION_OPTIONS" :key="region">
                <input v-model="certificateInput.regions" type="checkbox" :value="region" />{{ region }}
              </label>
              <input
                v-model="certificateInput.otherRegion"
                class="hub-plate__certificate-input"
                aria-label="기타 소독지역"
                placeholder="기타 지역 입력"
                :disabled="!certificateInput.regions.includes('기타')"
              />
            </div>
          </template>
        </DisinfectionCertificate>
        <p v-else class="hub-plate__empty">표시할 소독필증 정보가 없습니다.</p>
      </section>
    </div>

    <p v-if="captureStatus" class="message" role="status">{{ captureStatus }}</p>
    <section
      class="vehicle-register__card vehicle-register__results hub-plate__history"
      aria-labelledby="plate-history-title"
    >
      <header class="vehicle-register__results-header">
        <h2 id="plate-history-title"><List aria-hidden="true" />최근 인식 기록</h2>
        <form class="hub-plate__filters" @submit.prevent="search">
          <label
            >조회 기간<input v-model="draft.date" type="date" aria-label="인식 기록 조회 날짜"
          /></label>
          <select v-model="draft.direction" aria-label="출입 방향">
            <option value="">전체 방향</option>
            <option>입차</option>
            <option>출차</option>
          </select>
          <select v-model="draft.status" aria-label="소독 진행 상태">
            <option value="">전체 상태</option>
            <option v-for="(value, key) in PLATE_STATUS" :key="key" :value="key">
              {{ value.label }}
            </option>
          </select>
          <button class="vehicle-register__submit hub-plate__search" type="submit">
            조회
          </button>
        </form>
      </header>
      <!-- 전체 인식 건수를 기준으로 행 높이를 나눠 검색 결과가 적을 때도 행이 커지지 않게 합니다. -->
      <div
        class="vehicle-register__table"
        :style="{ '--vehicle-result-rows': HUB_PLATE_EVENTS.length + 1 }"
      >
        <table aria-label="최근 번호판 인식 기록">
          <thead>
            <tr>
              <th scope="col">번호</th>
              <th scope="col">인식 시각</th>
              <th scope="col">차량번호</th>
              <th scope="col">차량 유형</th>
              <th scope="col">출입 방향</th>
              <th scope="col">소독 진행 상태</th>
              <th scope="col">처리 결과</th>
              <th scope="col">상세</th>
            </tr>
          </thead>
          <tbody>
            <!-- 상세 버튼은 같은 ID를 영상, 인식 결과, 필증에 전달합니다. -->
            <tr
              v-for="(item, index) in records"
              :key="item.id"
              :class="{ 'facility-overview__selected': selected?.id === item.id }"
            >
              <td>{{ index + 1 }}</td>
              <td>{{ dateText(item) }}</td>
              <th scope="row">{{ item.plate }}</th>
              <td>{{ item.kind }}</td>
              <td>
                <span
                  class="hub-plate__tag"
                  :class="
                    item.direction === '입차' ? 'hub-plate__tag--green' : 'hub-plate__tag--red'
                  "
                >
                  <component
                    :is="item.direction === '입차' ? ArrowRight : ArrowLeft"
                    aria-hidden="true"
                  />{{ item.direction }}
                </span>
              </td>
              <td>
                <span
                  class="hub-plate__tag"
                  :class="'hub-plate__status--' + PLATE_STATUS[item.status].tone"
                >
                  <component :is="statusIcons[item.status]" aria-hidden="true" />{{
                    PLATE_STATUS[item.status].label
                  }}
                </span>
              </td>
              <td>{{ item.result }}</td>
              <td>
                <button
                  class="hub-plate__detail-button"
                  type="button"
                  :aria-label="item.plate + ' 상세'"
                  :aria-pressed="selected?.id === item.id"
                  @click="selectedId = item.id"
                >
                  상세
                </button>
              </td>
            </tr>
            <tr v-if="!records.length">
              <td colspan="8" class="vehicle-register__empty">
                조회 조건에 맞는 인식 기록이 없습니다.
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
  </div>
</template>
