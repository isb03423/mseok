<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { Video } from 'lucide-vue-next'
import { api, apiMessage } from '../api/client.js'
import { getData, postData } from '../api/operations.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import ApiQueryStatus from './ApiQueryStatus.vue'
import { showToast } from '../utils/feedback.js';

const props = defineProps({ facilityId: Number, preview: String, recognitionBlocked: Boolean, recordTime: String })
const emit = defineEmits(['recognized'])
const recognizing = defineModel('recognizing', { type: Boolean, default: false })
const opened = ref(false)
const cameraId = ref('')
const stream = ref('')
const mjpegImage = ref(null)
const overlayUrl = ref('')
const overlayBoxes = ref([])
const connecting = ref(false)
let recognitionRequest
const cameras = useApiQuery(() => opened.value, (_, signal) =>
  getData('/hub/camera-streams', { facilityId: props.facilityId }, signal))
const cameraName = computed(() => cameras.data.value?.cameras.find((camera) => camera.cameraId === cameraId.value)?.cameraName)
const cameraStatus = computed(() => stream.value ? '현장 영상' : props.preview ? '인식 이미지' : '연결 대기')

function closeStream() {
  // 화면에서 이미지를 내리기 전에 주소를 비워 브라우저의 원본 수신을 끊습니다.
  mjpegImage.value?.removeAttribute('src')
  stream.value = ''
  overlayUrl.value = ''
  overlayBoxes.value = []
}

onBeforeUnmount(() => {
  recognitionRequest?.abort()
  closeStream()
})

function reportPlaybackError() {
  showToast('이 브라우저에서 영상을 재생하지 못했습니다.', 'error')
}

// 영상과 별도로 탐지 좌표를 받아 이미지 크기에 맞는 비율로 변환합니다.
watch(overlayUrl, (url, _, onCleanup) => {
  if (!url) return
  const request = new AbortController()
  let timer
  onCleanup(() => {
    request.abort()
    clearTimeout(timer)
  })

  async function refreshBoxes() {
    try {
      const response = await fetch(url, { signal: request.signal })
      if (response.status === 404) {
        // 재생 주소가 만료되면 영상 연결을 다시 누를 때까지 탐지 조회를 멈춥니다.
        overlayBoxes.value = []
        request.abort()
        return
      }
      if (!response.ok) throw new Error('Detection overlay unavailable')
      const { width, height, boxes } = await response.json()
      if (request.signal.aborted) return
      overlayBoxes.value = width > 0 && height > 0 && Array.isArray(boxes)
        ? boxes.filter((box) => Array.isArray(box) && box.length === 4 && box.every(Number.isFinite))
          .map(([left, top, right, bottom]) => ({
            left: `${left * 100 / width}%`,
            top: `${top * 100 / height}%`,
            width: `${(right - left) * 100 / width}%`,
            height: `${(bottom - top) * 100 / height}%`,
          }))
        : []
    } catch {
      if (!request.signal.aborted) overlayBoxes.value = []
    } finally {
      if (!request.signal.aborted) timer = setTimeout(refreshBoxes, 150)
    }
  }

  refreshBoxes()
})

// 영상 요청은 카메라를 선택하고 연결 버튼을 눌렀을 때만 보냅니다.
async function openStream() {
  if (!cameraId.value || connecting.value) return
  closeStream()
  connecting.value = true
  try {
    // 카메라의 MJPEG 원본 프레임을 브라우저에서 바로 받을 재생 주소를 요청합니다.
    const path = '/hub/cameras/' + cameraId.value + '/live-sessions'
    const session = await postData(path + '?protocol=MJPEG')
    const playbackUrl = session.playbackUrl ?? session.streamUrl
    if (!playbackUrl) throw new Error('Missing camera URL')
    const url = new URL(playbackUrl, window.location.origin)
    if (!['http:', 'https:'].includes(url.protocol)) throw new Error('Invalid camera URL')
    stream.value = url.href
    if (session.overlayUrl) {
      const overlay = new URL(session.overlayUrl, url)
      if (overlay.origin === url.origin) overlayUrl.value = overlay.href
    }
  } catch (error) {
    // 사용자가 누른 영상 연결의 결과는 기존 영상 카드에 새 문단을 추가하지 않고 알립니다.
    showToast(apiMessage(error, '실시간 영상에 연결하지 못했습니다. 다시 시도해 주세요.'), 'error');
  } finally {
    connecting.value = false
  }
}

// 버튼을 누를 때만 Spring에 현재 카메라 프레임의 OCR을 요청하고 결과를 부모 화면에 전달합니다.
async function recognizePlate() {
  if (!overlayUrl.value || recognizing.value || props.recognitionBlocked) return
  const request = new AbortController()
  recognitionRequest = request
  recognizing.value = true
  try {
    const response = await api.post('/hub/cameras/' + cameraId.value + '/plate-recognitions', undefined, {
      params: { facilityId: props.facilityId },
      signal: request.signal,
    })
    if (request.signal.aborted) return
    const result = response.data
    switch (result.recognitionStatus) {
      case 'NO_FRAME':
        showToast('수신된 영상이 없습니다. 영상이 나오면 다시 눌러 주세요.', 'warning', { dedupeWithEvent: false })
        break
      case 'BUSY':
        showToast('카메라에서 번호판을 인식 중입니다. 잠시 후 다시 눌러 주세요.', 'warning', { dedupeWithEvent: false })
        break
      default:
        emit('recognized', result)
        if (!result.plateNumber || result.recognitionStatus === 'FAIL') {
          showToast('번호판 글자를 읽지 못했습니다. 위치를 조정해 다시 시도하거나 직접 입력해 주세요.', 'warning',
            { dedupeWithEvent: false })
        } else if (result.recognitionStatus === 'LOW_CONFIDENCE') {
          showToast('인식된 번호를 확인하고 필요하면 정정해 주세요.', 'warning', { dedupeWithEvent: false })
        }
    }
  } catch (error) {
    if (!request.signal.aborted) {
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
      </div>
      <div v-else-if="preview" class="hub-camera-stream__image">
        <img :src="preview" alt="선택한 번호판 인식 기록의 이미지" />
      </div>
      <div v-else class="hub-camera-stream__empty">
        <Video :size="32" aria-hidden="true" />
        <p>현장 카메라를 연결해 주세요.</p>
      </div>
      <time v-if="recordTime" class="hub-plate__camera-time">{{ recordTime }}</time>
    </div>
    <div class="hub-plate__camera-label" :class="{ 'hub-plate__camera-label--waiting': !stream }">
      <span aria-hidden="true"></span>{{ cameraStatus }}<template v-if="stream && cameraName"><b>|</b>{{ cameraName }}</template>
    </div>
    <div class="hub-camera-stream__toolbar">
      <button v-if="!opened" type="button" class="hub-plate__detail-button" @click="opened = true">카메라 조회</button>
      <template v-else-if="cameras.data.value?.cameras.length">
        <select v-model="cameraId" :disabled="connecting || recognizing" aria-label="현장 카메라" @change="closeStream">
          <option value="">카메라 선택</option>
          <option v-for="camera in cameras.data.value.cameras" :key="camera.cameraId" :value="camera.cameraId">
            {{ camera.cameraName }}
          </option>
        </select>
        <button type="button" class="hub-plate__detail-button" :disabled="!cameraId || connecting || recognizing" @click="openStream">
          영상 연결
        </button>
        <button v-if="stream" type="button" class="hub-plate__detail-button" :disabled="recognizing" @click="closeStream">
          영상 닫기
        </button>
        <button v-if="overlayUrl" type="button" class="hub-plate__detail-button"
          :disabled="recognizing || recognitionBlocked" :aria-busy="recognizing" @click="recognizePlate">
          {{ recognizing ? '번호판 인식 중…' : '번호판 인식' }}
        </button>
      </template>
      <p v-else-if="cameras.data.value">등록된 카메라가 없습니다.</p>
    </div>
    <ApiQueryStatus :pending="connecting" label="현장 영상 연결 중" />
    <ApiQueryStatus :pending="cameras.pending.value" :error="cameras.error.value" @retry="cameras.retry" />
  </div>
</template>
