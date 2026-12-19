<!-- 거점소독시설관리자의 번호판 인식 화면 -->

<script setup>
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import {
  Camera,
  ClipboardList,
  Maximize,
  Minimize,
  ScanLine,
} from 'lucide-vue-next'
import cameraImage from '../assets/images/hub-camera-demo.png'
import DisinfectionCertificate from '../components/DisinfectionCertificate.vue'
import { HUB_PLATE_EVENTS } from '../api/hubPlateDemo.js'
import { api, apiMessage, isDemoMode } from '../api/client.js'
import { displayDateTime, getData, kstDateTime, postData, vehicleTypes } from '../api/operations.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import ApiQueryStatus from '../components/ApiQueryStatus.vue'
import HubCameraStream from '../components/HubCameraStream.vue'
import HubCertificateIssueDialog from '../components/HubCertificateIssueDialog.vue'
import { showConnectionWarning, showToast } from '../utils/feedback.js';

const props = defineProps({ facility: { type: String, required: true }, facilityId: Number })
const demoMode = isDemoMode()
const REGION_OPTIONS = ['발생지', '위험지역', '관리지역', '기타']
// 시연 모드에서는 대표 인식 건의 소독지역 선택 상태를 화면에 보관합니다.
const demoInput = reactive({ plate: '', regions: [], otherRegion: '' })
const enlarged = ref(false)
const expandButton = ref(null)
const cameraPhoto = ref(null)
const cameraPlate = ref(null)
const writing = ref(false)
const issueDialog = ref(null)
const issuedNow = ref(null)
const issueBusy = computed(() => Boolean(issueDialog.value?.active))
const correctingPlate = ref(false)
const plateDraft = ref('')
const plateInput = ref(null)
const edit = reactive({ plate: '', region: '', regions: [] })
const confirmedRegistration = ref(null)
const recognizing = ref(false)
// 같은 수신 장애가 이어지는 동안 알림을 하나만 유지합니다.
let eventWarning;
// 화면 진입 시각 이후에 새로 인식된 실시간 이벤트만 받기 위해 초기 커서를 현재 시각으로 둡니다.
let eventCursor = { since: new Date().toISOString() }
let eventTimer
let eventRequest
const EVENT_POLL_MS = 5000
const liveEvent = ref(null)

// 버튼 응답과 외부 인식 이벤트의 응답 형식이 같아 결과 영역을 같은 방식으로 채웁니다.
function showRecognition(result) {
  const id = result.recognitionId ?? result.eventId
  if (id === liveEvent.value?.id) return
  const recognizedAt = kstDateTime(result.recognizedAt)
  liveEvent.value = {
    id,
    plate: result.plateNumber ?? '',
    kind: vehicleTypes[result.vehicleCategory] ?? result.vehicleCategory ?? '—',
    name: result.maskedDriverName ?? '',
    phone: result.maskedDriverPhone ?? '',
    date: recognizedAt.slice(0, 10),
    time: recognizedAt.slice(11, 19),
    receivedAt: Date.parse(result.recognizedAt),
    registered: result.registered,
    status: result.recognitionStatus === 'SUCCESS' ? 'processing' : 'error',
  }
}

// 수신한 시각과 인식 ID를 기억해 화면을 연 뒤 새로 들어온 실시간 인식 이벤트만 반영합니다.
async function pollPlateEvents() {
  const request = new AbortController()
  eventRequest = request
  try {
    const response = await getData('/hub/plate-events', { facilityId: props.facilityId, ...eventCursor }, request.signal)
    if (request.signal.aborted) return
    eventWarning?.close();
    eventWarning = undefined;
    if (response.nextCursor) eventCursor = response.nextCursor
    const latest = response.events?.at(-1)
    // 이전 이벤트가 늦게 도착해도 버튼으로 받은 최신 결과나 작성 중인 내용을 덮어쓰지 않습니다.
    if (latest && !recognizing.value && !writing.value && !correctingPlate.value && !issueBusy.value
      && Date.parse(latest.recognizedAt) >= (liveEvent.value?.receivedAt ?? 0)) {
      const isNew = (latest.recognitionId ?? latest.eventId) !== liveEvent.value?.id
      showRecognition(latest)
      if (isNew && latest.recognitionStatus === 'LOW_CONFIDENCE') {
        showToast('인식된 번호를 확인하고 필요하면 정정해 주세요.', 'warning', { dedupeWithEvent: false })
      } else if (isNew && latest.recognitionStatus === 'FAIL') {
        showToast('번호판 글자를 읽지 못했습니다. 다시 시도하거나 직접 입력해 주세요.', 'warning',
          { dedupeWithEvent: false })
      }
    }
  } catch (error) {
    if (!request.signal.aborted && !eventWarning) {
      eventWarning = showConnectionWarning('번호판 인식 알림', apiMessage(error,
        '새 인식 기록을 받지 못했습니다. 자동으로 다시 연결합니다.'));
    }
  } finally {
    if (!request.signal.aborted) eventTimer = setTimeout(pollPlateEvents, EVENT_POLL_MS)
  }
}

onMounted(() => {
  if (!demoMode) pollPlateEvents()
})
onUnmounted(() => {
  clearTimeout(eventTimer)
  eventRequest?.abort()
  eventWarning?.close();
})

// API 모드에서는 과거 이력을 자동 표시하지 않고, 실시간으로 인식된 번호판이 있을 때만 결과를 채웁니다.
const selected = computed(() => (demoMode ? HUB_PLATE_EVENTS[0] : liveEvent.value))
const recognition = useApiQuery(() => !demoMode && selected.value?.id,
  (id, signal) => getData('/hub/plate-recognitions/' + id, {}, signal))
const certificateId = computed(() => issuedNow.value?.certificateId ?? recognition.data.value?.certificateId)
const serial = computed(() => issuedNow.value?.certificateNo ?? certificate.data.value?.certificateNo ?? '미발급')
const certificate = useApiQuery(() => !demoMode && certificateId.value,
  (id, signal) => getData('/hub/disinfection-certificates/' + id, {}, signal))
const completed = computed(() => Boolean(issuedNow.value || certificateId.value))
// 발급 직후에는 성공 응답을 반영하고, 기존 필증의 만료 여부는 상세 조회 응답을 따릅니다.
const certificateStatus = computed(() => {
  if (!completed.value) return '미발급'
  return certificate.data.value?.status === 'EXPIRED' ? '만료' : '유효'
})
const canPrint = computed(() => demoMode ? completed.value : Boolean(certificate.data.value))
const canEdit = computed(() => !demoMode && !recognizing.value
  && Boolean(recognition.data.value && !completed.value))
const canIssue = computed(() => Boolean(plateNumber.value && !completed.value && !correctingPlate.value
  && !writing.value && !issueBusy.value && (demoMode || canEdit.value)))
const registered = computed(() => {
  if (demoMode) return selected.value?.registered
  if (confirmedRegistration.value?.plate === edit.plate.trim()) return confirmedRegistration.value.registered
  return edit.plate.trim() === selected.value?.plate ? selected.value.registered : undefined
})
watch(() => selected.value?.id, () => {
  issuedNow.value = null
  edit.plate = selected.value?.plate ?? ''
  edit.region = ''
  edit.regions = []
  confirmedRegistration.value = null
  correctingPlate.value = false
  plateDraft.value = ''
})
// 기타 지역 선택을 해제하면 함께 입력했던 지역명도 비워 불필요한 값이 저장되지 않게 합니다.
watch(() => edit.regions.includes('기타'), (checked) => {
  if (!checked) edit.region = ''
})

const plateNumber = computed(() => {
  const record = selected.value
  if (!record) return ''
  if (!demoMode) return confirmedRegistration.value?.serverPlate ?? (edit.plate.trim() || record.plate)
  return demoInput.plate.trim() || (record.status === 'error' ? '' : record.plate)
})
const canCorrectPlate = computed(() => Boolean(selected.value && (demoMode ? !completed.value : canEdit.value)))
// 인식된 차량번호와 등록 상태가 모두 확인된 경우에만 구분·등록 배지를 표시하고, 데이터가 없으면 —로 표시합니다.
const hasRecognitionMeta = computed(() => Boolean(selected.value && plateNumber.value && registered.value !== undefined))
const regionText = computed(() =>
  demoInput.regions
    .map((region) => region === '기타' ? demoInput.otherRegion.trim() : region)
    .filter(Boolean).join(', ') || '미선택',
)
const dateText = (record) => record.date.replaceAll('-', '.') + ' ' + record.time

// 현재 선택된 인식 기록의 값을 공통 필증 표로 전달합니다. 데이터가 없는 항목은 공통 필증에서 —로 표시됩니다.
const certificateDetails = computed(() => {
  const record = selected.value
  if (!record) {
    return {
      facility: props.facility,
      completion: '진행중',
    }
  }
  if (!demoMode) {
    const issued = certificate.data.value
    const detail = recognition.data.value
    const samePlate = edit.plate.trim() === record.plate
    const vehicleCategory = issued ? issued.vehicleType
      : detail && 'vehicleCategory' in detail ? detail.vehicleCategory
        : undefined
    const purpose = vehicleCategory !== undefined
      ? (vehicleTypes[vehicleCategory] ?? vehicleCategory ?? '—')
      : samePlate ? record.kind : '—'
    const otherRegion = edit.regions.includes('기타') ? edit.region : ''
    return {
      plate: issued?.plateNumber ?? edit.plate, purpose, facility: issued?.facilityName ?? props.facility,
      name: issued?.maskedDriverName
        ?? (detail && 'maskedDriverName' in detail ? detail.maskedDriverName : samePlate ? record.name : ''),
      phone: issued?.maskedDriverPhone
        ?? (detail && 'maskedDriverPhone' in detail ? detail.maskedDriverPhone : samePlate ? record.phone : ''),
      route: [issued?.routeFrom ?? detail?.routeFrom, issued?.routeTo ?? detail?.routeTo].filter(Boolean).join(' → '),
      region: issued?.region ?? [edit.regions.join(', '), otherRegion].filter(Boolean).join(' · '),
      date: displayDateTime(issued?.disinfectedAt ?? issuedNow.value?.completedAt), treatment: issued?.disinfectionNote,
      completion: completed.value ? '완료' : '진행중',
    }
  }
  const complete = completed.value
  return {
    name: record.name || '',
    phone: record.phone || '',
    plate: plateNumber.value,
    purpose: record.kind,
    route: record.route || '',
    facility: props.facility,
    region: complete ? regionText.value : '',
    treatment: complete ? '차량 내외부 분무소독, 차량운전자소독' : '',
    date: complete ? dateText(record) : '',
    completion: complete ? '완료' : '진행중',
  }
})

// 번호판 인식 결과 상단의 정정 버튼을 누르면 번호판 칸을 입력 상태로 전환합니다.
async function startPlateCorrection() {
  if (!canCorrectPlate.value || writing.value) return
  plateDraft.value = plateNumber.value
  correctingPlate.value = true
  await nextTick()
  plateInput.value?.focus()
  plateInput.value?.select()
}

function cancelPlateCorrection() {
  correctingPlate.value = false
  plateDraft.value = ''
}

// 정정한 차량번호를 시연 상태 또는 서버 방문 초안에 반영합니다.
async function applyPlateCorrection() {
  const nextPlate = plateDraft.value.trim()
  if (!nextPlate) {
    showToast('정정할 차량번호를 입력해 주세요.', 'warning')
    return
  }
  if (demoMode) {
    demoInput.plate = nextPlate
    correctingPlate.value = false
    showToast('차량번호를 정정했습니다.')
    return
  }
  const previousPlate = edit.plate
  edit.plate = nextPlate
  const saved = await saveVisit()
  if (saved) {
    correctingPlate.value = false
  } else {
    edit.plate = previousPlate
  }
}

// 저장과 발급 모두 현재 편집값을 같은 방문 초안에 반영합니다.
function persistVisit(record, info, payload) {
  if (info.hasVisitDraft) {
    return api.patch('/hub/visits/' + info.visitId, payload).then((response) => response.data)
  }
  return postData('/hub/visits', { ...payload, facilityId: props.facilityId, recognitionId: record.id })
}

function visitPayload(plate) {
  return {
    plateNumber: plate,
    disinfectionZoneType: edit.regions.join(', ') || undefined,
    regionName: edit.regions.includes('기타') ? edit.region.trim() || undefined : undefined,
  }
}

// 방문 초안이 있으면 번호를 정정하고, 처음 작성하는 인식 건은 방문에 연결합니다.
async function saveVisit() {
  const record = selected.value
  const info = recognition.data.value
  if (!record || !info || writing.value || issueBusy.value || completed.value) return false
  const requested = edit.plate.trim()
  if (!requested) {
    showToast('먼저 차량 번호 정정에서 차량번호를 입력해 주세요.', 'warning')
    return false
  }
  writing.value = true
  try {
    const response = await persistVisit(record, info, visitPayload(requested))
    confirmedRegistration.value = { plate: requested, serverPlate: response.plateNumber, registered: response.registered }
    showToast(response.registered ? '방문 초안이 저장되었습니다. 등록 차량입니다.' :
      '방문 초안이 저장되었습니다. 차량 등록 정보를 확인해 주세요.', response.registered ? 'success' : 'warning');
    recognition.retry()
    return true
  } catch (error) {
    showToast(apiMessage(error, '방문 초안을 저장하지 못했습니다. 차량번호와 소속 시설을 확인해 주세요.'), 'error');
    return false
  } finally {
    writing.value = false
  }
}

// 확인 후 초안을 저장하고, 실제 발급 성공 응답을 받았을 때만 작성 상태를 완료로 바꿉니다.
function issueCurrentCertificate() {
  if (!canIssue.value) return
  const record = selected.value
  const plate = plateNumber.value
  if (demoMode) {
    issuedNow.value = { certificateNo: record.certificate }
    showToast('시연용 소독필증을 발급했습니다.')
    return
  }
  const info = recognition.data.value
  const payload = visitPayload(plate)
  issueDialog.value?.open({
    plate,
    async prepare() {
      const latest = recognition.data.value ?? info
      try {
        const response = await persistVisit(record, latest, payload)
        const id = response.visitId ?? latest.visitId
        if (id == null) throw new Error('Missing visit ID')
        return id
      } finally {
        // 응답이 끊겼어도 재조회하면 서버에 저장된 초안을 찾아 이어서 발급할 수 있습니다.
        recognition.retry()
      }
    },
  })
}

// 확인창에서 현재 작성 건의 발급을 마친 뒤 필증번호와 완료 상태를 채웁니다.
function applyIssuedCertificate(result) {
  issuedNow.value = result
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

// 미리보기와 번호판을 PNG로 합치고, 다운로드 요청 결과는 화면 상단에만 표시합니다.
function captureImage() {
  const photo = cameraPhoto.value
  if (!photo?.naturalWidth || !selected.value) {
    showToast('시연 이미지를 아직 읽지 못했습니다. 잠시 후 다시 눌러 주세요.', 'warning');
    return;
  }
  const canvas = document.createElement('canvas')
  canvas.width = photo.naturalWidth
  canvas.height = photo.naturalHeight
  const context = canvas.getContext('2d')
  if (!context) {
    showToast('시연 이미지를 저장하지 못했습니다. 다른 브라우저에서 다시 시도해 주세요.', 'error');
    return;
  }
  context.drawImage(photo, 0, 0)
  const size = Math.round(canvas.width * 0.055)
  context.font = `bold ${size}px sans-serif`
  context.textAlign = 'center'
  context.textBaseline = 'middle'
  const plate = plateNumber.value
  // 번호판 오버레이에서 현재 모드의 배경과 글자색을 읽어 PNG에도 적용합니다.
  if (cameraPlate.value) {
    const width = context.measureText(plate).width + size;
    const plateStyle = getComputedStyle(cameraPlate.value);
    context.fillStyle = plateStyle.backgroundColor;
    context.fillRect(canvas.width * 0.52 - width / 2, canvas.height * 0.695, width, size * 1.4);
    context.fillStyle = plateStyle.color;
    context.fillText(plate, canvas.width * 0.52, canvas.height * 0.695 + size * 0.7);
  }
  const link = document.createElement('a')
  link.download = '번호판-시연-' + selected.value.id + '.png'
  link.href = canvas.toDataURL('image/png')
  link.click()
  showToast('시연 화면 이미지를 내려받습니다.', 'info');
}

// 완료된 기록만 인쇄할 수 있습니다. 인쇄용 CSS는 소독필증 영역만 남깁니다.
async function printCertificate() {
  if (!canPrint.value || writing.value) return
  if (!demoMode) {
    writing.value = true
    try {
      await postData('/hub/disinfection-certificates/' + certificateId.value + '/reprint', {})
    } catch (error) {
      showToast(apiMessage(error, '필증 출력 이력을 기록하지 못했습니다. 다시 시도해 주세요.'), 'error');
      return
    } finally {
      writing.value = false
    }
  }
  window.print()
}
</script>

<template>
  <div class="vehicle-register vehicle-register--fill-results hub-plate">
    <p class="overview-intro">
      실시간 현장 영상으로 차량 번호판을 인식하고, 번호 정정 및 소독필증을 작성합니다.
    </p>

    <!-- 왼쪽 전체를 현장 영상 카메라에 배정하고, 오른쪽 상단에 번호판 인식 결과, 하단에 소독필증 작성을 배치합니다. -->
    <div class="hub-plate__workspace">
      <!-- 인식 이미지와 실시간 영상은 같은 카메라 프레임에서 확인합니다. -->
      <section
        class="vehicle-register__card hub-plate__camera"
        :class="{ 'hub-plate__camera--expanded': enlarged }"
        aria-label="번호판 인식 영상 미리보기"
        @keydown.esc="closeCamera"
      >
        <!-- 이미지와 번호판을 같은 프레임에 놓아 크게 보기에서도 번호판이 올바른 위치에 남도록 합니다. -->
        <div v-if="demoMode" class="hub-plate__camera-frame">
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
        <HubCameraStream v-else v-model:recognizing="recognizing" class="hub-plate__camera-frame"
          :facility-id="props.facilityId" :preview="recognition.data.value?.imageUrl"
          :record-time="selected ? selected.date + ' ' + selected.time : ''"
          :recognition-blocked="writing || correctingPlate || issueBusy" @recognized="showRecognition" />
        <div v-if="demoMode" class="hub-plate__camera-label">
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
            v-if="demoMode"
            type="button"
            aria-label="시연 이미지 저장"
            :disabled="!selected"
            @click="captureImage"
          >
            <Camera aria-hidden="true" />
          </button>
          <a v-else-if="recognition.data.value?.imageUrl" :href="recognition.data.value.imageUrl"
            target="_blank" rel="noopener noreferrer" aria-label="인식 이미지 열기"><Camera aria-hidden="true" /></a>
        </div>
        <time v-if="demoMode && selected" class="hub-plate__camera-time"
          >{{ selected.date }} {{ selected.time }}</time
        >
      </section>

      <div class="hub-plate__panel">
        <section
          class="vehicle-register__card hub-plate__result"
          aria-labelledby="plate-result-title"
        >
          <header class="gps-panel__header">
            <h2 id="plate-result-title"><ScanLine aria-hidden="true" />번호판 인식 결과</h2>
            <div class="hub-plate__result-actions">
              <template v-if="correctingPlate">
                <button
                  type="submit"
                  form="plate-correction-form"
                  class="gps-panel__button"
                  :disabled="writing"
                >
                  적용
                </button>
                <button
                  type="button"
                  class="gps-panel__button"
                  :disabled="writing"
                  @click="cancelPlateCorrection"
                >
                  취소
                </button>
              </template>
              <button
                v-else
                type="button"
                class="gps-panel__button"
                :disabled="!canCorrectPlate || writing || issueBusy"
                @click="startPlateCorrection"
              >
                차량 번호 정정
              </button>
            </div>
          </header>
          <ApiQueryStatus :pending="recognition.pending.value" :error="recognition.error.value" @retry="recognition.retry" />
          <div class="hub-plate__result-body">
            <!-- 정정 버튼을 눌렀을 때만 번호판 영역에서 직접 차량번호를 수정할 수 있습니다. -->
            <form
              v-if="correctingPlate"
              id="plate-correction-form"
              class="hub-plate__correction"
              @submit.prevent="applyPlateCorrection"
            >
              <input
                ref="plateInput"
                v-model.trim="plateDraft"
                class="hub-plate__number hub-plate__number-input"
                aria-label="차량번호 정정 입력"
                placeholder="차량번호를 입력해 주세요."
                maxlength="20"
                required
                :disabled="writing"
                @keydown.esc.prevent="cancelPlateCorrection"
              />
            </form>
            <strong v-else class="hub-plate__number">{{ plateNumber || '—' }}</strong>
            <dl class="hub-plate__result-meta">
              <div>
                <dt>차량 구분</dt>
                <dd>
                  <span v-if="hasRecognitionMeta" class="hub-plate__tag hub-plate__tag--blue">{{
                    registered ? '축산관계차량' : '확인 필요'
                  }}</span>
                  <template v-else>—</template>
                </dd>
              </div>
              <div>
                <dt>등록 여부</dt>
                <dd>
                  <span
                    v-if="hasRecognitionMeta"
                    class="vehicle-register__badge"
                    :class="{ 'vehicle-register__badge--danger': !registered }"
                    >{{ registered ? '등록됨' : '미확인' }}</span
                  >
                  <template v-else>—</template>
                </dd>
              </div>
            </dl>
          </div>
        </section>

        <section
          class="vehicle-register__card hub-plate__certificate"
          aria-labelledby="plate-certificate-title"
        >
          <form v-if="canEdit" id="plate-visit-draft" hidden @submit.prevent="saveVisit"></form>
          <header class="gps-panel__header">
            <h2 id="plate-certificate-title">
              <ClipboardList aria-hidden="true" />소독필증 작성
            </h2>
            <!-- 저장과 출력 버튼을 오른쪽 그룹으로 묶어 제목과 시선 흐름을 분리합니다. -->
            <div class="hub-plate__certificate-actions">
              <ApiQueryStatus :pending="writing" label="소독필증 작업 처리 중" />
              <span
                class="vehicle-register__badge"
                :class="{ 'hub-plate__badge--danger': certificateStatus !== '유효' }"
                role="status"
              >{{ certificateStatus }}</span>
              <button v-if="canEdit" type="submit" form="plate-visit-draft" class="gps-panel__button" :disabled="writing || issueBusy">
                저장
              </button>
              <button
                class="gps-panel__button hub-plate__issue"
                type="button"
                :disabled="!canIssue"
                @click="issueCurrentCertificate"
              >
                발급
              </button>
              <button
                class="gps-panel__button hub-plate__print"
                type="button"
                :disabled="!canPrint || writing || issueBusy"
                @click="printCertificate"
              >
                출력
              </button>
            </div>
          </header>
          <ApiQueryStatus :pending="certificate.pending.value" :error="certificate.error.value" @retry="certificate.retry" />
          <DisinfectionCertificate
            class="hub-plate__paper"
            heading-tag="h3"
            :serial="serial"
            :details="certificateDetails"
            :notice="completed ? undefined : '소독 완료 기록을 확인할 수 없습니다.'"
          >
            <template #completion>
              <!-- 발급이 성공할 때까지 작성 중인 소독 기록은 진행중으로 표시합니다. -->
              <span
                class="vehicle-register__badge"
                :class="{ 'hub-plate__completion--pending': !completed }"
                role="status"
              >
                {{ certificateDetails.completion }}
              </span>
            </template>
            <template v-if="demoMode && selected && !completed" #region>
              <span class="hub-plate__print-only">{{ regionText }}</span>
              <!-- 기타 오른쪽 입력칸은 항상 표시하되 기타 체크박스를 선택했을 때만 입력할 수 있습니다. -->
              <div class="hub-plate__region-field">
                <label v-for="region in REGION_OPTIONS" :key="region">
                  <input v-model="demoInput.regions" type="checkbox" :value="region" />{{ region }}
                </label>
                <input
                  v-model="demoInput.otherRegion"
                  class="hub-plate__certificate-input"
                  aria-label="기타 소독지역"
                  placeholder="소독지역명 입력"
                  :disabled="!demoInput.regions.includes('기타')"
                />
              </div>
            </template>
            <template v-else-if="!canPrint" #region>
              <div class="hub-plate__region-field">
                <label v-for="region in REGION_OPTIONS" :key="region">
                  <input v-model="edit.regions" type="checkbox" :value="region" :disabled="!canEdit || writing || issueBusy" />{{ region }}
                </label>
                <input
                  v-model.trim="edit.region"
                  form="plate-visit-draft"
                  class="hub-plate__certificate-input"
                  aria-label="소독지역명"
                  placeholder="소독지역명 입력"
                  maxlength="50"
                  :disabled="!canEdit || writing || issueBusy || !edit.regions.includes('기타')"
                />
              </div>
            </template>
          </DisinfectionCertificate>
        </section>
      </div>
    </div>
    <HubCertificateIssueDialog v-if="!demoMode" ref="issueDialog" @issued="applyIssuedCertificate" />
  </div>
</template>
