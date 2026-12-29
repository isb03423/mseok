<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { Video } from 'lucide-vue-next'
import { api, apiMessage } from '../api/client.js'
import { getData, postData } from '../api/operations.js'
import { openSharedSseStream } from '../api/sharedSse.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import ApiQueryStatus from './ApiQueryStatus.vue'
import { showToast } from '../utils/feedback.js';

const props = defineProps({
  facilityId: Number, preview: String, recognitionBlocked: Boolean, recordTime: String,
  samplePreview: String, autoConnect: Boolean,
})
const STATUS_TIMEOUT_MS = 5000
const FIRST_FRAME_TIMEOUT_MS = 8000
const RENEW_BEFORE_MS = 30000
const emit = defineEmits(['recognized'])
const recognizing = defineModel('recognizing', { type: Boolean, default: false })
const opened = ref(Boolean(props.autoConnect))
const cameraId = ref('')
const stream = ref('')
const mjpegImage = ref(null)
const previewImage = ref(null)
const overlayUrl = ref('')
const overlayExpiresAt = ref(null)
const annotatedVideo = ref(false)
const overlayBoxes = ref([])
const ultrasonic = ref(null)
const connecting = ref(false)
const videoNeedsReconnect = ref(false)
const statusNeedsReconnect = ref(false)
const sensorTriggerId = ref(null)
const handledTriggerId = ref(null)
let recognitionRequest
let active = true
let connectToken = 0
// 시연 카메라와 등록된 실제 카메라 모두 같은 연결 도구를 사용합니다.
const cameras = useApiQuery(() => (opened.value ? (props.facilityId ?? 'current') : false), (_, signal) => props.samplePreview
  ? Promise.resolve({ cameras: [{ cameraId: 'sample', cameraName: 'Camera 01' }] })
  : getData('/hub/camera-streams', { facilityId: props.facilityId }, signal))
const cameraList = computed(() => Array.isArray(cameras.data.value?.cameras) ? cameras.data.value.cameras : [])
const cameraName = computed(() => cameraList.value.find((camera) => camera.cameraId === cameraId.value)?.cameraName)
const reconnectNeeded = computed(() => props.autoConnect && !cameras.pending.value && !connecting.value
  && (!stream.value || videoNeedsReconnect.value || statusNeedsReconnect.value))
const cameraStatus = computed(() => {
  if (reconnectNeeded.value) return '영상 재연결 필요'
  if (stream.value) return annotatedVideo.value ? '번호판 탐지 영상' : '현장 영상'
  return displayedPreview.value ? '인식 이미지' : '연결 대기'
})
const displayedPreview = computed(() => props.preview || props.samplePreview)
// 화면의 캡처 버튼은 실제로 표시되는 영상 또는 이미지를 사용합니다.
function captureFrame(filename, drawOverlay) {
  const photo = stream.value ? mjpegImage.value : previewImage.value
  if (!photo?.naturalWidth) {
    showToast('이미지를 아직 읽지 못했습니다. 잠시 후 다시 눌러 주세요.', 'warning')
    return
  }
  try {
    const canvas = document.createElement('canvas')
    canvas.width = photo.naturalWidth
    canvas.height = photo.naturalHeight
    const context = canvas.getContext('2d')
    context.drawImage(photo, 0, 0)
    drawOverlay?.(context, canvas)
    const link = document.createElement('a')
    link.download = filename
    link.href = canvas.toDataURL('image/png')
    link.click()
    showToast('화면 이미지를 내려받습니다.', 'info')
  } catch {
    // 외부 영상의 캡처가 제한될 경우 기록 이미지를 직접 확인할 수 있습니다.
    if (props.preview) window.open(props.preview, '_blank', 'noopener,noreferrer')
    else showToast('이미지를 저장하지 못했습니다.', 'error')
  }
}
defineExpose({ captureFrame })
const distanceCm = computed(() => Number.isFinite(ultrasonic.value?.distanceM)
  ? ultrasonic.value.distanceM * 100 : null)
const automaticPending = computed(() => Boolean(sensorTriggerId.value && sensorTriggerId.value !== handledTriggerId.value
  && !props.recognitionBlocked))
const canRecognize = computed(() => Boolean(overlayUrl.value || (props.samplePreview && stream.value)))
const ultrasonicStatus = computed(() => {
  if (!overlayUrl.value) return '거리 연동 대기'
  if (ultrasonic.value?.status === 'UNSUPPORTED') return 'AI 거리 응답 없음'
  if (ultrasonic.value?.status === 'EXPIRED') return '영상 다시 연결 필요'
  if (ultrasonic.value?.status === 'OFFLINE') return '센서 연결 실패'
  if (ultrasonic.value?.status === 'NO_MEASUREMENT') return '측정값 없음'
  if (distanceCm.value === null) return '측정 대기'
  if (ultrasonic.value?.detected) return distanceCm.value >= 10 && distanceCm.value <= 20 ? '감지 중' : '감지 유지'
  return '범위 밖'
})

function closeStream() {
  connectToken += 1
  connecting.value = false
  videoNeedsReconnect.value = false
  statusNeedsReconnect.value = false
  // 화면에서 이미지를 내리기 전에 주소를 비워 브라우저의 영상 수신을 끊습니다.
  mjpegImage.value?.removeAttribute('src')
  stream.value = ''
  annotatedVideo.value = false
  overlayUrl.value = ''
  overlayExpiresAt.value = null
  overlayBoxes.value = []
  ultrasonic.value = null
  sensorTriggerId.value = null
}

watch(() => props.autoConnect, (enabled) => {
  if (enabled) opened.value = true
})

watch(() => props.facilityId, () => {
  closeStream()
  cameraId.value = ''
})

// 자동 연결 화면에서는 카메라 목록이 준비되면 첫 번째 카메라를 선택해 바로 연결합니다.
watch(cameraList, (list) => {
  if (!props.autoConnect || !list.length) return
  const hasSelected = list.some((camera) => camera.cameraId === cameraId.value)
  if (!hasSelected) cameraId.value = list[0].cameraId
  if (!stream.value && !connecting.value) openStream()
}, { immediate: true })

function reconnectCamera() {
  if (!reconnectNeeded.value || recognizing.value) return
  closeStream()
  cameraId.value = ''
  cameras.retry()
}

onBeforeUnmount(() => {
  active = false
  recognitionRequest?.abort()
  closeStream()
})

function reportPlaybackError() {
  if (!active || !stream.value) return
  if (props.autoConnect) videoNeedsReconnect.value = true
  showToast('이 브라우저에서 영상을 재생하지 못했습니다.', 'error')
}

// 수동으로 연 영상도 시청 중에는 갱신하고, 닫거나 주소가 바뀌면 이전 예약을 취소합니다.
watch(stream, (url, _, onCleanup) => {
  if (!url || props.samplePreview) return
  const frameTimer = props.autoConnect ? setTimeout(() => {
    if (!mjpegImage.value?.naturalWidth) videoNeedsReconnect.value = true
  }, FIRST_FRAME_TIMEOUT_MS) : null
  const remaining = overlayExpiresAt.value - Date.now()
  // 짧은 세션은 남은 시간의 절반에 갱신해 즉시 반복 요청을 막습니다.
  const renewalDelay = Math.max(remaining - RENEW_BEFORE_MS, remaining / 2)
  const renewalTimer = remaining > 0 ? setTimeout(renewStream, renewalDelay) : null
  const expirationTimer = !overlayUrl.value && remaining > 0 ? setTimeout(() => {
    videoNeedsReconnect.value = true
    renewStream()
  }, remaining) : null
  onCleanup(() => {
    clearTimeout(frameTimer)
    clearTimeout(renewalTimer)
    clearTimeout(expirationTimer)
  })
})

// 서명된 영상 세션의 SSE에서 센서와 탐지 상태를 받습니다.
watch(overlayUrl, (url, _, onCleanup) => {
  if (!url) return
  let statusTimer
  function clearStatus(status) {
    overlayBoxes.value = []
    ultrasonic.value = { status }
    sensorTriggerId.value = null
    statusNeedsReconnect.value = true
    if (status === 'EXPIRED') {
      clearTimeout(statusTimer)
      videoNeedsReconnect.value = true
      if (overlayUrl.value === url) renewStream()
    }
  }
  function watchStatusTimeout() {
    clearTimeout(statusTimer)
    if (props.autoConnect) statusTimer = setTimeout(() => clearStatus('OFFLINE'), STATUS_TIMEOUT_MS)
  }
  watchStatusTimeout()
  const expiration = overlayExpiresAt.value
  const scope = props.facilityId != null && cameraId.value && Number.isFinite(expiration)
    ? JSON.stringify(['camera-status', props.facilityId, cameraId.value, new URL(url).origin]) : null
  const connection = openSharedSseStream(url, scope, {
    authenticated: false,
    forwardEvent({ event, data }) {
      if (event !== 'message') return null
      try {
        const { width, height, boxes, ultrasonic, recognitionTriggerId, recognitionReady, videoStalled } = JSON.parse(data)
        const reading = ultrasonic && { status: ultrasonic.status, distanceM: ultrasonic.distanceM, detected: ultrasonic.detected }
        return { event, data: JSON.stringify({ width, height, boxes, ultrasonic: reading, recognitionTriggerId, recognitionReady, videoStalled }) }
      } catch {
        return null
      }
    },
    onNotFound: () => clearStatus('EXPIRED'),
    onError: () => clearStatus('OFFLINE'),
    onAuthError: () => clearStatus('OFFLINE'),
    onEvent({ event, data }) {
      if (event === 'expired') {
        clearStatus('EXPIRED')
        connection.close()
        return
      }
      if (event !== 'message') return
      let status
      try {
        status = JSON.parse(data)
      } catch {
        clearStatus('OFFLINE')
        return
      }
      if (!status || typeof status !== 'object') return
      watchStatusTimeout()
      statusNeedsReconnect.value = false
      if (status.videoStalled === true) videoNeedsReconnect.value = true
      const { width, height, boxes, ultrasonic: reading, recognitionTriggerId, recognitionReady } = status
      ultrasonic.value = reading ?? { status: 'UNSUPPORTED' }
      sensorTriggerId.value = reading?.detected && /^[0-9a-f]{32}$/.test(recognitionTriggerId) ? recognitionTriggerId : null
      overlayBoxes.value = !annotatedVideo.value && width > 0 && height > 0 && Array.isArray(boxes)
        ? boxes.filter((box) => Array.isArray(box) && box.length === 4 && box.every(Number.isFinite))
          .map(([left, top, right, bottom]) => ({
            left: `${left * 100 / width}%`,
            top: `${top * 100 / height}%`,
            width: `${(right - left) * 100 / width}%`,
            height: `${(bottom - top) * 100 / height}%`,
          }))
        : []
      // 자동 OCR이 준비되면 수동 버튼과 같은 인식 API로 해당 감지의 결과를 받습니다.
      if (sensorTriggerId.value && recognitionReady) recognizePlate(sensorTriggerId.value)
    },
  })
  // 대표 탭의 서명 주소와 무관하게 각 탭에서 발급받은 영상 세션의 만료 시각을 지킵니다.
  const timer = Number.isFinite(expiration) ? setTimeout(() => {
    clearStatus('EXPIRED')
    connection.close()
  }, Math.max(0, expiration - Date.now())) : null
  onCleanup(() => {
    clearTimeout(timer)
    clearTimeout(statusTimer)
    connection.close()
  })
})

function openStream() {
  return requestSession(false)
}

function renewStream() {
  if (active && stream.value) return requestSession(true)
}

// 갱신 중에는 기존 영상을 계속 보여 주고, 닫힌 화면에 늦게 도착한 응답은 버립니다.
async function requestSession(renewing) {
  if (!cameraId.value || connecting.value) return
  if (!renewing) closeStream()
  const token = connectToken
  connecting.value = true
  try {
    if (props.samplePreview) {
      stream.value = props.samplePreview
      return
    }
    // AI 처리 영상의 재생 주소와 센서 상태 조회 주소를 요청합니다.
    const path = '/hub/cameras/' + cameraId.value + '/live-sessions'
    const session = await postData(path + '?protocol=MJPEG')
    if (!active || token !== connectToken) return
    const playbackUrl = session.playbackUrl ?? session.streamUrl
    if (!playbackUrl) throw new Error('Missing camera URL')
    const url = new URL(playbackUrl, window.location.origin)
    if (!['http:', 'https:'].includes(url.protocol)) throw new Error('Invalid camera URL')
    const overlay = session.overlayUrl ? new URL(session.overlayUrl, url) : null
    const expiration = Date.parse(session.expiresAt)
    if (expiration <= Date.now() || (renewing && url.href === stream.value)) {
      throw new Error('Expired camera session')
    }
    if (renewing) closeStream()
    annotatedVideo.value = session.annotated === true
    overlayExpiresAt.value = expiration
    stream.value = url.href
    overlayUrl.value = overlay?.origin === url.origin ? overlay.href : ''
  } catch (error) {
    if (!active || token !== connectToken) return
    if (props.autoConnect) videoNeedsReconnect.value = true
    // 영상 연결 실패는 기존 영상 카드에 새 문단을 추가하지 않고 알립니다.
    showToast(apiMessage(error, '실시간 영상에 연결하지 못했습니다. 다시 시도해 주세요.'), 'error');
  } finally {
    if (token === connectToken) connecting.value = false
  }
}

// 수동 인식과 센서 감지의 결과를 같은 요청과 이벤트로 처리합니다.
async function recognizePlate(triggerId = null) {
  if (!canRecognize.value || recognizing.value || props.recognitionBlocked) return
  // 시연 영상은 이미 준비된 인식 기록을 사용하므로 실제 카메라에 요청하지 않습니다.
  if (props.samplePreview) {
    showToast('번호판 인식이 완료되었습니다.')
    return
  }
  if (triggerId && triggerId === handledTriggerId.value) return
  const request = new AbortController()
  recognitionRequest = request
  recognizing.value = true
  try {
    const response = await api.post('/hub/cameras/' + cameraId.value + '/plate-recognitions', undefined, {
      params: { facilityId: props.facilityId, ...(triggerId ? { triggerId } : {}) },
      signal: request.signal,
    })
    if (request.signal.aborted) return
    const result = response.data
    switch (result.recognitionStatus) {
      case 'NO_FRAME':
        if (props.autoConnect && !triggerId) videoNeedsReconnect.value = true
        if (!triggerId) showToast('수신된 영상이 없습니다. 영상이 나오면 다시 눌러 주세요.', 'warning', { dedupeWithEvent: false })
        break
      case 'BUSY':
        if (!triggerId) showToast('카메라에서 번호판을 인식 중입니다. 잠시 후 다시 눌러 주세요.', 'warning', { dedupeWithEvent: false })
        break
      case 'TRIGGER_EXPIRED':
        if (triggerId) handledTriggerId.value = triggerId
        break
      default:
        if (triggerId) handledTriggerId.value = triggerId
        emit('recognized', result)
    }
  } catch (error) {
    if (!request.signal.aborted) {
      if (triggerId) handledTriggerId.value = triggerId
      showToast(apiMessage(error, '번호판 인식에 실패했습니다. 잠시 후 다시 시도해 주세요.'), 'error')
    }
  } finally {
    recognizing.value = false
    recognitionRequest = undefined
  }
}
</script>

<template>
  <div class="hub-camera-stream">
    <!-- 영상이 카메라 카드의 중앙을 채우고 연결 작업은 하단에 모읍니다. -->
    <div class="hub-camera-stream__viewport">
      <div v-if="stream" class="hub-camera-stream__image">
        <img ref="mjpegImage" :src="stream" alt="현장 실시간 영상" @error="reportPlaybackError" />
        <div class="pointer-events-none absolute inset-0 overflow-hidden" aria-hidden="true">
          <span v-for="(box, index) in overlayBoxes" :key="index" class="hub-plate__detection-box"
            data-plate-box :style="box"></span>
        </div>
        <slot name="overlay" />
      </div>
      <div v-else-if="displayedPreview" class="hub-camera-stream__image">
        <img ref="previewImage" :src="displayedPreview" alt="선택한 번호판 인식 기록의 이미지" />
        <slot name="overlay" />
      </div>
      <div v-else class="hub-camera-stream__empty">
        <Video :size="32" aria-hidden="true" />
        <p>{{ cameras.pending.value || connecting ? '현장 카메라에 연결하는 중입니다.' : '현장 카메라를 연결해 주세요.' }}</p>
      </div>
      <time v-if="recordTime" class="hub-plate__camera-time">{{ recordTime }}</time>
    </div>
    <div class="hub-plate__camera-label" :class="{ 'hub-plate__camera-label--waiting': reconnectNeeded || (!stream && !displayedPreview) }">
      <span aria-hidden="true"></span>{{ cameraStatus }}<template v-if="cameraName"><b>|</b>{{ cameraName }}</template>
    </div>
    <div class="hub-camera-stream__toolbar">
      <!-- 자동 인식 연동 점검용 임시 표시입니다. -->
      <div v-if="stream" class="hub-camera-stream__distance" :class="{ 'hub-camera-stream__distance--active': ultrasonic?.detected }">
        <span>초음파 거리</span>
        <strong data-ultrasonic-distance>{{ distanceCm === null ? '—' : `${distanceCm.toFixed(1)} cm` }}</strong>
        <span data-ultrasonic-status>{{ ultrasonicStatus }}</span>
      </div>
      <template v-if="autoConnect">
        <p v-if="cameras.error.value">{{ cameras.error.value }}</p>
        <p v-else-if="cameras.data.value && !cameraList.length">등록된 카메라가 없습니다.</p>
        <button v-if="reconnectNeeded" type="button" class="hub-plate__detail-button" :disabled="recognizing" @click="reconnectCamera">
          재연결
        </button>
      </template>
      <button v-else-if="!opened" type="button" class="hub-plate__detail-button" @click="opened = true">카메라 조회</button>
      <template v-else-if="cameraList.length">
        <select v-model="cameraId" :disabled="connecting || recognizing" aria-label="현장 카메라" @change="closeStream">
          <option value="">카메라 선택</option>
          <option v-for="camera in cameraList" :key="camera.cameraId" :value="camera.cameraId">
            {{ camera.cameraName }}
          </option>
        </select>
        <button type="button" class="hub-plate__detail-button" :disabled="!cameraId || connecting || recognizing" @click="openStream">
          영상 연결
        </button>
        <button v-if="stream" type="button" class="hub-plate__detail-button" :disabled="recognizing" @click="closeStream">
          영상 닫기
        </button>
      </template>
      <p v-else-if="cameras.data.value">등록된 카메라가 없습니다.</p>
      <button v-if="canRecognize" type="button" class="hub-plate__detail-button"
        :disabled="reconnectNeeded || recognizing || automaticPending || recognitionBlocked" :aria-busy="recognizing || automaticPending" @click="recognizePlate()">
        {{ recognizing || automaticPending ? '번호판 인식 중…' : '번호판 인식' }}
      </button>
    </div>
    <ApiQueryStatus :pending="connecting" label="현장 영상 연결 중" />
    <ApiQueryStatus :pending="cameras.pending.value" :error="autoConnect ? '' : cameras.error.value" @retry="cameras.retry" />
  </div>
</template>
