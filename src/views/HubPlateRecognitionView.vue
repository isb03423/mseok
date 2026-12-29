<!-- 거점소독시설관리자의 번호판 인식 화면 -->

<script setup>
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import {
  ClipboardList,
  Maximize,
  Minimize,
  ScanLine,
} from 'lucide-vue-next'
import cameraImage from '../assets/images/hub-camera-demo.png'
import DisinfectionCertificate from '../components/DisinfectionCertificate.vue'
import {
  HUB_PLATE_EVENTS, loadDemoAdmission, loadDemoPlateCorrection, saveDemoPlateCorrection, submitDemoAdmission,
  DEMO_ADMISSION_KEY,
} from '../api/hubPlateDemo.js'
import { api, apiMessage, isDemoMode } from '../api/client.js'
import {
  decideVisitEntry, displayDateTime, displayDisinfectionRegion, getData, kstDateTime, loadCertificateDestinations,
  DISINFECTION_ZONE_OPTIONS, postData, subscribePlateEvents, vehicleTypes,
} from '../api/operations.js'
import { DEMO_LIVESTOCK_FACILITIES } from '../api/adminDemoAuth.js'
import { disinfectionLocality } from '../constants/koreanDistricts.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import ApiQueryStatus from '../components/ApiQueryStatus.vue'
import AppConfirmDialog from '../components/AppConfirmDialog.vue'
import InlineFeedback from '../components/InlineFeedback.vue'
import HubCameraStream from '../components/HubCameraStream.vue'
import HubCertificateIssueDialog from '../components/HubCertificateIssueDialog.vue'
import { updateAdminPhoneInput } from '../utils/adminPhone.js'
import { showConnectionWarning, showToast } from '../utils/feedback.js';

const props = defineProps({
  facility: { type: String, required: true },
  facilityId: Number,
  facilityAddress: String,
  facilityRegion: String,
})
const demoMode = isDemoMode()
const OTHER_TREATMENT = '기타 소독'
const TREATMENT_OPTIONS = ['차량 내부 소독', '차량 외부 소독', '운전자 소독', OTHER_TREATMENT]
const DEFAULT_TREATMENTS = ['차량 외부 소독', '운전자 소독']
// 새 필증은 외부 소독과 운전자 소독을 기본 선택하고, 여러 항목을 정해진 순서로 저장합니다.
const treatments = ref([...DEFAULT_TREATMENTS])
const otherTreatment = ref('')
// 등록 정보가 없는 차량에 한해 작성자가 필증 항목을 직접 입력합니다.
const manualDetails = reactive({ name: '', phone: '' })
const certificateForm = ref(null)
// 동명 시설도 ID로 구분하고 필증에 표시할 때만 시설명을 사용합니다.
const editedDestinationId = ref(null)
const destinations = useApiQuery(() => !demoMode, (_, signal) => loadCertificateDestinations(signal))
const destinationOptions = computed(() => demoMode ? DEMO_LIVESTOCK_FACILITIES : destinations.data.value ?? [])
const treatmentText = computed(() => TREATMENT_OPTIONS.filter((item) => treatments.value.includes(item))
  .map((item) => item === OTHER_TREATMENT && otherTreatment.value.trim()
    ? `${item} (${otherTreatment.value.trim()})` : item).join(', '))
// 기타 소독 선택을 해제하면 입력했던 설명도 제거합니다.
watch(() => treatments.value.includes(OTHER_TREATMENT), (checked) => {
  if (!checked) otherTreatment.value = ''
})
// 시연 기록의 번호 정정값만 별도로 보관하고 필증 입력 상태는 공통으로 사용합니다.
const demoPlate = ref(demoMode ? loadDemoPlateCorrection() : '')
const enlarged = ref(false)
const expandButton = ref(null)
const writing = ref(false)
const issueDialog = ref(null)
const issuedNow = ref(null)
const issueBusy = computed(() => Boolean(issueDialog.value?.active))
const correctingPlate = ref(false)
const plateDraft = ref('')
const plateInput = ref(null)
const edit = reactive({ region: '', regions: [] })
// 현재 인식 건의 최종 차량번호와 등록 상태를 함께 보관해 상세 재조회 중에도 이전 OCR 번호가 나오지 않게 합니다.
const confirmedRegistration = ref(null)
const recognizing = ref(false)
const admissionDraft = reactive({ reason: '' })
const savedAdmission = ref(null)
const pendingAdmission = ref(null)
const admissionBusy = ref(false)
const admissionError = ref('')
const admissionFormError = ref('')

// 같은 수신 장애가 이어지는 동안 알림을 하나만 유지합니다.
let eventWarning;
// 화면 진입 시각 이후에 새로 인식된 실시간 이벤트만 받기 위해 초기 커서를 현재 시각으로 둡니다.
let eventCursor = { since: new Date().toISOString() }
let rewindCursor
let eventTimer
let eventRequest
let eventStream
let streamConnected = false
let eventRefreshQueued = false
let pendingEvent = null
let eventActive = true
const EVENT_POLL_MS = 5000
const liveEvent = ref(null)

function earlierCursor(first, second) {
  if (!first) return second
  if (!second) return first
  const timeDifference = Date.parse(first.since) - Date.parse(second.since)
  if (timeDifference !== 0) return timeDifference < 0 ? first : second
  return (first.afterEventId ?? Infinity) <= (second.afterEventId ?? Infinity) ? first : second
}

// 버튼 응답과 외부 인식 이벤트의 응답 형식이 같아 결과 영역을 같은 방식으로 채웁니다.
function showRecognition(result) {
  const id = result.recognitionId ?? result.eventId
  if (id == null) return
  if (id === liveEvent.value?.id) {
    // 같은 인식 ID는 새 작업을 열지 않고 상세를 다시 읽어 서버의 최신 정정 정보를 반영합니다.
    if (!writing.value && !issueBusy.value && !admissionBusy.value) recognition.refresh()
    return
  }
  if (Date.parse(result.recognizedAt) < (liveEvent.value?.receivedAt ?? 0)) return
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
    candidateRegistered: result.candidateRegistered,
    status: result.recognitionStatus === 'SUCCESS' ? 'processing' : 'error',
  }
  if (!result.plateNumber || result.recognitionStatus === 'FAIL') {
    showToast('번호판 글자를 읽지 못했습니다. 위치를 조정해 다시 시도하거나 직접 입력해 주세요.', 'warning',
      { dedupeWithEvent: false })
  } else if (result.recognitionStatus === 'LOW_CONFIDENCE') {
    showToast('인식된 번호를 확인하고 필요하면 정정해 주세요.', 'warning', { dedupeWithEvent: false })
  }
}

function applyPendingRecognition() {
  const latest = pendingEvent
  if (!latest) return
  const sameRecognition = (latest.recognitionId ?? latest.eventId) === liveEvent.value?.id
  if (recognizing.value || writing.value || (correctingPlate.value && !sameRecognition)
    || issueBusy.value || pendingAdmission.value || admissionBusy.value) return
  pendingEvent = null
  showRecognition(latest)
}

watch([recognizing, writing, correctingPlate, issueBusy, pendingAdmission, admissionBusy], applyPendingRecognition)

// 수신한 시각과 인식 ID를 기억해 화면을 연 뒤 새로 들어온 실시간 인식 이벤트만 반영합니다.
async function pollPlateEvents() {
  if (!eventActive) return
  clearTimeout(eventTimer)
  if (eventRequest) {
    eventRefreshQueued = true
    return
  }
  const request = new AbortController()
  eventRequest = request
  let failed = false
  const cursor = earlierCursor(rewindCursor, eventCursor)
  rewindCursor = undefined
  try {
    const response = await getData('/hub/plate-events', { facilityId: props.facilityId, ...cursor }, request.signal)
    if (request.signal.aborted) return
    eventWarning?.close();
    eventWarning = undefined;
    if (response.nextCursor) eventCursor = response.nextCursor
    const latest = response.events?.at(-1)
    if (latest) pendingEvent = latest
    applyPendingRecognition()
    if (response.events?.length === 100 && response.nextCursor) eventRefreshQueued = true
  } catch (error) {
    failed = true
    if (cursor !== eventCursor) rewindCursor = earlierCursor(cursor, rewindCursor)
    if (!request.signal.aborted && !eventWarning) {
      eventWarning = showConnectionWarning('번호판 인식 알림', apiMessage(error,
        '새 인식 기록을 받지 못했습니다. 자동으로 다시 연결합니다.'));
    }
  } finally {
    eventRequest = undefined
    if (!request.signal.aborted && eventActive) {
      if (eventRefreshQueued && !failed) {
        eventRefreshQueued = false
        pollPlateEvents()
      } else if (failed || !streamConnected) {
        eventRefreshQueued = false
        eventTimer = setTimeout(pollPlateEvents, EVENT_POLL_MS)
      }
    }
  }
}

onMounted(() => {
  if (demoMode) return
  pollPlateEvents()
  eventStream = subscribePlateEvents(props.facilityId, {
    onOpen: () => {
      streamConnected = true
      pollPlateEvents()
    },
    onEvent: ({ event, data }) => {
      if (event !== 'plate-event') return
      let payload
      try { payload = JSON.parse(data) } catch { return }
      // OCR 저장이 늦어져 인식 시각이 현재 커서보다 앞설 경우도 SSE ID부터 다시 조회합니다.
      if (Number.isSafeInteger(payload?.eventId) && Number.isFinite(Date.parse(payload.recognizedAt))) {
        rewindCursor = earlierCursor(rewindCursor, { since: payload.recognizedAt, afterEventId: payload.eventId - 1 })
      }
      pollPlateEvents()
    },
    onError: () => {
      streamConnected = false
      if (!eventRequest) pollPlateEvents()
    },
    onAuthError: () => {
      streamConnected = false
      if (!eventRequest) pollPlateEvents()
    },
  })
})
onUnmounted(() => {
  eventActive = false
  eventStream?.close()
  clearTimeout(eventTimer)
  eventRequest?.abort()
  eventWarning?.close();
})

// API 모드에서는 화면 진입 이후의 실시간 인식 결과만 표시합니다.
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
  return ({ EXPIRED: '만료', USED: '사용 완료' })[certificate.data.value?.status] ?? '유효'
})
const canPrint = computed(() => demoMode ? completed.value : Boolean(certificate.data.value))
const canEdit = computed(() => !recognizing.value && !recognition.pending.value
  && Boolean((demoMode ? selected.value : recognition.data.value) && !completed.value))
const canIssue = computed(() => Boolean(canWriteCertificate.value && !completed.value && !correctingPlate.value
  && !writing.value && !issueBusy.value && canEdit.value))
const registered = computed(() => {
  if (demoMode) return HUB_PLATE_EVENTS.some((item) => item.plate === plateNumber.value && item.registered)
  if (confirmedRegistration.value) return confirmedRegistration.value.registered
  return selected.value?.registered
})
watch(() => selected.value?.id, () => {
  issuedNow.value = null
  edit.region = ''
  edit.regions = []
  confirmedRegistration.value = null
  if (writing.value) return
  correctingPlate.value = false
  plateDraft.value = ''
}, { flush: 'sync' })
// 상세 API는 최종 번호판 및 등록 여부의 기준입니다. 입력 중인 plateDraft는 별도 상태라 건드리지 않습니다.
watch(recognition.data, (detail) => {
  if (!detail || !selected.value || !('plateNumber' in detail)) return
  const plate = detail.plateNumber ?? ''
  confirmedRegistration.value = { serverPlate: plate, registered: detail.registered,
    candidateRegistered: detail.candidateRegistered }
})
const regionNameLimit = 50
watch(() => edit.regions.includes('기타'), (checked) => {
  if (!checked) edit.region = ''
})

const plateNumber = computed(() => {
  const record = selected.value
  if (!record) return ''
  if (!demoMode) return confirmedRegistration.value?.serverPlate ?? record.plate
  return demoPlate.value.trim() || record.plate
})
// 시연 이미지와 실제 인식 이미지는 모두 같은 카메라 프레임으로 표시합니다.
const samplePreview = demoMode ? cameraImage : undefined
const candidateRegistered = computed(() => {
  if (demoMode) return null
  if (confirmedRegistration.value) return confirmedRegistration.value.candidateRegistered
  return selected.value?.candidateRegistered
})
// 이전에 차량 연결 없이 저장된 후보 번호만 정정으로 확정합니다.
// 새 인식 건은 신뢰도와 관계없이 서버의 등록 여부에 따라 업무를 진행합니다.
// 시설 목록과 인식 상세의 도착 순서와 관계없이 운행 계획의 도착지를 기본으로 선택합니다.
const plannedDestination = computed(() => {
  const detail = recognition.data.value
  if (!detail || (detail.plateNumber != null && detail.plateNumber !== plateNumber.value)) return null
  return detail
})
const destinationFacilityId = computed({
  get: () => editedDestinationId.value ?? plannedDestination.value?.destinationFacilityId ?? '',
  set: (id) => { editedDestinationId.value = id },
})
const destinationName = computed(() =>
  destinationOptions.value.find((item) => item.facilityId === destinationFacilityId.value)?.facilityName)
const routeText = computed(() => [props.facility, destinationName.value].filter(Boolean).join(' → '))

const needsPlateConfirmation = computed(() => Boolean(plateNumber.value && typeof candidateRegistered.value === 'boolean'))
// 미등록 차량은 서버가 기록한 승인 결과가 있어야 필증을 작성할 수 있습니다.
const requiresAdmission = computed(() => Boolean(plateNumber.value && !needsPlateConfirmation.value && registered.value === false))
const admission = computed(() => {
  const detail = recognition.data.value
  if (!demoMode && detail?.plateNumber === plateNumber.value && detail.manualDecision) {
    return { decision: detail.manualDecision, purpose: detail.visitPurpose, reason: detail.manualDecisionReason }
  }
  const saved = savedAdmission.value
  return saved?.recognitionId === selected.value?.id && saved?.plateNumber === plateNumber.value ? saved : null
})
// 승인에 성공한 판정은 입력란과 판정 동작을 잠가 승인된 정보를 유지합니다.
const admissionApproved = computed(() => admission.value?.decision === 'APPROVED')
const entryResult = computed(() => recognition.data.value?.entryResult ?? savedAdmission.value?.entryResult)
const canWriteCertificate = computed(() => Boolean(plateNumber.value && !needsPlateConfirmation.value && entryResult.value !== 'NOT_ENTERED'
  && (registered.value === true || (requiresAdmission.value && admissionApproved.value))))
const admissionLabel = computed(() => {
  if (admissionApproved.value) return '출입 승인'
  if (admission.value?.decision === 'REJECTED') return '출입 거부'
  return '판정 대기'
})
const admissionUnavailable = computed(() => {
  if (demoMode || admission.value) return ''
  const detail = recognition.data.value
  if (recognition.pending.value) return '방문 기록을 확인 중입니다.'
  if (!detail || detail.visitId == null || detail.plateNumber !== plateNumber.value || detail.registered !== false) {
    return '방문 기록을 확인한 후 출입을 판정할 수 있습니다.'
  }
  if (detail.entryResult !== 'WAITING') return '출입 대기 상태인 방문만 판정할 수 있습니다.'
  return ''
})
const canRequestAdmission = computed(() => requiresAdmission.value && !admission.value && !admissionUnavailable.value
  && !pendingAdmission.value && !admissionBusy.value && !completed.value && !correctingPlate.value
  && !writing.value && !issueBusy.value && !recognizing.value)

// 정정된 번호로 바뀌면 다른 차량에 이전 판정이 남지 않도록 입력과 승인 정보를 초기화합니다.
watch([() => selected.value?.id, plateNumber], ([id, plate], previous) => {
  if (demoMode && previous?.[1] && previous[1] !== plate) {
    sessionStorage.removeItem(DEMO_ADMISSION_KEY)
  }
  savedAdmission.value = demoMode ? loadDemoAdmission(id, plate) : null
  admissionDraft.reason = savedAdmission.value?.reason ?? ''
  pendingAdmission.value = null
  admissionError.value = ''
  admissionFormError.value = ''
  if (!completed.value) {
    // 차량이 바뀌면 선택한 분류와 기타 설명을 비웁니다.
    edit.regions = []
    edit.region = ''
    treatments.value = [...DEFAULT_TREATMENTS]
    otherTreatment.value = ''
    Object.assign(manualDetails, { name: '', phone: '' })
    editedDestinationId.value = null
  }
}, { immediate: true })

// 다른 관리자가 판정을 저장했거나 응답이 유실된 경우 상세 조회로 확정된 판정을 복원합니다.
watch(admission, (result) => {
  if (result && !admissionBusy.value) {
    // 저장된 판정을 다시 열어도 공통 출입 사유 입력란에 서버의 사유를 복원합니다.
    admissionDraft.reason = result.reason ?? ''
    pendingAdmission.value = null
  }
})

function requestAdmission(decision) {
  if (!canRequestAdmission.value) return
  const reason = admissionDraft.reason.trim()
  if (!reason) {
    admissionFormError.value = '출입 사유를 입력해 주세요.'
    return
  }
  if (reason.length > 255) {
    admissionFormError.value = '출입 사유는 255자 이내로 입력해 주세요.'
    return
  }
  admissionFormError.value = ''
  admissionError.value = ''
  // 시연과 실제 요청의 입력값은 같습니다. 실제 방문 ID는 서버 판정 저장에 사용합니다.
  pendingAdmission.value = { recognitionId: selected.value.id, visitId: recognition.data.value?.visitId,
    plateNumber: plateNumber.value, reason, decision }
}

async function confirmAdmission() {
  if (!pendingAdmission.value || admissionBusy.value) return
  const request = pendingAdmission.value
  if (!demoMode && (selected.value?.id !== request.recognitionId || plateNumber.value !== request.plateNumber
    || recognition.data.value?.visitId !== request.visitId || admissionUnavailable.value || admission.value)) {
    pendingAdmission.value = null
    showToast('현재 방문 기록을 다시 확인해 주세요.', 'warning')
    return
  }
  admissionBusy.value = true
  admissionError.value = ''
  try {
    let result
    if (demoMode) {
      result = await submitDemoAdmission(request)
    } else {
      const response = await decideVisitEntry(request.visitId, {
        decision: request.decision, reason: request.reason,
      })
      if (response.entryId !== request.visitId || response.manualDecision !== request.decision) {
        throw new Error('Invalid entry decision response')
      }
      result = { recognitionId: request.recognitionId, plateNumber: request.plateNumber,
        decision: response.manualDecision, purpose: response.visitPurpose, reason: response.reason,
        entryResult: response.entryResult }
    }
    if (selected.value?.id === result.recognitionId && plateNumber.value === result.plateNumber) {
      savedAdmission.value = result
      admissionDraft.reason = result.reason
    }
    pendingAdmission.value = null
    showToast(result.decision === 'APPROVED' ? '출입을 승인했습니다.' : '출입을 거부했습니다.')
  } catch (error) {
    admissionError.value = apiMessage(error, '출입 판정을 저장하지 못했습니다. 다시 시도해 주세요.')
  } finally {
    admissionBusy.value = false
    if (!demoMode) recognition.refresh()
  }
}

const canCorrectPlate = computed(() => Boolean(selected.value && (demoMode ? !completed.value
  : canEdit.value && !admission.value && (!entryResult.value || entryResult.value === 'WAITING'))))
// 인식된 차량번호와 등록 상태가 모두 확인된 경우에만 구분·등록 배지를 표시하고, 데이터가 없으면 —로 표시합니다.
const hasRecognitionMeta = computed(() => Boolean(selected.value && plateNumber.value && typeof registered.value === 'boolean'))
// 필증에 표시하는 주소는 시설에서 가져오고 발급 요청에는 선택 항목과 기타 내용만 보냅니다.
const disinfectionRegionFields = computed(() => ({
  disinfectionZoneType: DISINFECTION_ZONE_OPTIONS.filter((zone) => edit.regions.includes(zone)).join(', ') || undefined,
  regionName: edit.regions.includes('기타') ? edit.region.trim() : undefined,
}))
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
    const samePlate = plateNumber.value === record.plate
    const vehicleCategory = issued ? issued.vehicleType
      : detail && 'vehicleCategory' in detail ? detail.vehicleCategory
        : undefined
    const purpose = vehicleCategory !== undefined
      ? (vehicleTypes[vehicleCategory] ?? vehicleCategory ?? '—')
      : samePlate ? record.kind : '—'
    return {
      plate: issued?.plateNumber ?? plateNumber.value,
      purpose: requiresAdmission.value && !issued ? '—' : purpose,
      facility: issued?.facilityName ?? props.facility,
      name: issued?.maskedDriverName
        ?? (detail && 'maskedDriverName' in detail ? detail.maskedDriverName : samePlate ? record.name : ''),
      phone: issued?.maskedDriverPhone
        ?? (detail && 'maskedDriverPhone' in detail ? detail.maskedDriverPhone : samePlate ? record.phone : ''),
      route: issued ? [issued.routeFrom, issued.routeTo].filter(Boolean).join(' → ') : routeText.value,
      region: completed.value ? displayDisinfectionRegion(issued ?? issuedNow.value) : '',
      date: displayDateTime(issued?.disinfectedAt ?? issuedNow.value?.completedAt),
      treatment: issued ? issued.disinfectionNote : issuedNow.value?.disinfectionNote ?? treatmentText.value,
      completion: completed.value ? '완료' : '진행중',
    }
  }
  const complete = completed.value
  // 시연에서도 정정된 차량에 연결된 자료만 표시하고 실제 모드와 같은 항목 형식을 사용합니다.
  const vehicle = HUB_PLATE_EVENTS.find((item) => item.plate === plateNumber.value && item.registered)
  return {
    name: requiresAdmission.value ? manualDetails.name : vehicle?.name || '',
    phone: requiresAdmission.value ? manualDetails.phone : vehicle?.phone || '',
    plate: plateNumber.value,
    purpose: requiresAdmission.value ? '—' : vehicle?.kind || '',
    route: routeText.value,
    facility: props.facility,
    // 시연에서는 발급 후에만 계정의 시설 주소와 선택 내용을 합칩니다.
    region: complete ? displayDisinfectionRegion({
      facilityAddress: disinfectionLocality(props.facilityAddress) || props.facilityRegion || props.facilityAddress,
      ...disinfectionRegionFields.value,
    }) : '',
    treatment: treatmentText.value,
    date: complete ? dateText(record) : '',
    completion: complete ? '완료' : '진행중',
  }
})

// 번호판 인식 결과 상단의 정정 버튼을 누르면 번호판 칸을 입력 상태로 전환합니다.
async function startPlateCorrection() {
  if (!canCorrectPlate.value || writing.value || pendingAdmission.value || admissionBusy.value) return
  plateDraft.value = plateNumber.value
  correctingPlate.value = true
  await nextTick()
  plateInput.value?.focus()
  plateInput.value?.select()
}

function cancelPlateCorrection() {
  if (writing.value) return
  correctingPlate.value = false
  plateDraft.value = ''
}

// 정정한 차량번호를 시연 상태 또는 서버 방문 초안에 반영합니다.
async function applyPlateCorrection() {
  if (writing.value || (!demoMode && recognition.pending.value)) return
  const nextPlate = plateDraft.value.trim()
  if (!nextPlate) {
    showToast('정정할 차량번호를 입력해 주세요.', 'warning')
    return
  }
  if (demoMode) {
    demoPlate.value = nextPlate
    saveDemoPlateCorrection(nextPlate)
    correctingPlate.value = false
    showToast('차량번호를 정정했습니다.')
    return
  }
  if (await saveVisit(nextPlate)) correctingPlate.value = false
}

// 방문 초안은 차량번호만 저장하고 도착지 ID는 발급 요청에서 전달합니다.
function persistVisit(record, info, payload) {
  if (info.hasVisitDraft) {
    return api.patch('/hub/visits/' + info.visitId, payload).then((response) => response.data)
  }
  return postData('/hub/visits', { ...payload, facilityId: props.facilityId, recognitionId: record.id })
}

// 방문 초안이 있으면 번호를 정정하고, 처음 작성하는 인식 건은 방문에 연결합니다.
async function saveVisit(plate = plateNumber.value) {
  const record = selected.value
  const info = recognition.data.value
  if (!record || !info || recognition.pending.value || writing.value || issueBusy.value || completed.value) return false
  const requested = plate.trim()
  if (!requested) {
    showToast('먼저 차량번호 정정에서 차량번호를 입력해 주세요.', 'warning')
    return false
  }
  writing.value = true
  try {
    // 정정 요청에는 번호판만 보내고 소독필증 항목은 발급 시 함께 반영합니다.
    const response = await persistVisit(record, info, { plateNumber: requested })
    const finalPlate = response.plateNumber ?? requested
    confirmedRegistration.value = { serverPlate: finalPlate, registered: response.registered, candidateRegistered: null }
    showToast('차량번호를 정정했습니다.')
    recognition.retry()
    return true
  } catch (error) {
    showToast(apiMessage(error, '차량번호를 확인한 후 다시 시도해 주세요.'), 'error');
    return false
  } finally {
    writing.value = false
  }
}

// 확인 후 초안을 저장하고, 실제 발급 성공 응답을 받았을 때만 작성 상태를 완료로 바꿉니다.
function issueCurrentCertificate() {
  if (!canIssue.value || !certificateForm.value?.reportValidity() || !destinationName.value) return
  if (edit.regions.includes('기타') && !edit.region.trim()) return
  const record = selected.value
  const plate = plateNumber.value
  if (demoMode) {
    issueDialog.value?.open({ plate, issue: () => ({ certificateNo: record.certificate }) })
    return
  }
  const info = recognition.data.value
  const payload = { plateNumber: plate }
  // 미등록 차량은 필증에 입력한 성명·연락처를 완료 요청에 함께 전달합니다.
  const manualPayload = requiresAdmission.value ? {
    driverName: manualDetails.name.trim(),
    driverPhone: manualDetails.phone.trim(),
  } : {}
  issueDialog.value?.open({
    plate,
    ...manualPayload,
    routeFrom: props.facility?.trim() || undefined,
    destinationFacilityId: destinationFacilityId.value,
    // 완료 요청에 선택한 소독내용을 기존 필증의 disinfectionNote 필드로 전달합니다.
    disinfectionNote: treatmentText.value,
    ...disinfectionRegionFields.value,
    async prepare() {
      const latest = recognition.data.value ?? info
      try {
        if (!canWriteCertificate.value) throw new Error('출입 승인 필요')
        const response = await persistVisit(record, latest, payload)
        if (response.registered === false) {
          const approved = admission.value?.decision === 'APPROVED' && (response.plateNumber ?? plate) === plate
          confirmedRegistration.value = { serverPlate: response.plateNumber ?? plate, registered: false }
          if (!approved) throw new Error('출입 승인 필요')
        }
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
        <HubCameraStream v-model:recognizing="recognizing" class="hub-plate__camera-frame"
          auto-connect :facility-id="props.facilityId" :preview="recognition.data.value?.imageUrl"
          :sample-preview="samplePreview"
          :record-time="selected ? selected.date + ' ' + selected.time : ''"
          :recognition-blocked="writing || correctingPlate || issueBusy || Boolean(pendingAdmission) || admissionBusy" @recognized="showRecognition" />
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
        </div>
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
                  :disabled="writing || recognition.pending.value"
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
                :disabled="!canCorrectPlate || writing || issueBusy || Boolean(pendingAdmission) || admissionBusy"
                @click="startPlateCorrection"
              >
                차량번호 정정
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
                    >{{ registered ? '등록됨' : '미등록' }}</span
                  >
                  <template v-else>{{ plateNumber ? '확인 중' : '—' }}</template>
                </dd>
              </div>
              <!-- 번호판을 정정하는 동안에는 이전 인식 건의 운행 구분을 표시하지 않습니다. -->
              <div v-if="hasRecognitionMeta && !correctingPlate && recognition.data.value?.startedWithoutRoute">
                <dt>운행 구분</dt>
                <dd>사전 경로 미선택</dd>
              </div>
            </dl>
          </div>

          <!-- 미등록 차량은 출입 사유를 확인한 후에만 출입 판정을 기록합니다. -->
          <section v-if="requiresAdmission" class="hub-plate__admission flex flex-col gap-2" aria-labelledby="admission-title">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <h3 id="admission-title">미등록 차량 출입 판정</h3>
              <!-- 상태 배지와 판정 버튼을 한 줄에 두되 승인 버튼은 아래 입력 양식을 제출합니다. -->
              <div class="hub-plate__admission-controls flex flex-wrap items-center justify-end gap-2 ml-auto">
                <span class="vehicle-register__badge" :class="{ 'vehicle-register__badge--danger': !admissionApproved }" role="status">{{ admissionLabel }}</span>
                <div class="hub-plate__admission-actions">
                  <button type="submit" form="plate-admission-form" class="gps-panel__button hub-plate__approve" :disabled="!canRequestAdmission">승인</button>
                  <button type="button" class="gps-panel__button" :disabled="!canRequestAdmission" @click="requestAdmission('REJECTED')">거부</button>
                </div>
              </div>
            </div>
            <!-- 모드에 관계없이 같은 판정 입력란을 사용하고 실제 방문 상태에 따라 조작을 제한합니다. -->
            <p v-if="admissionUnavailable" class="hub-plate__admission-note" role="status">{{ admissionUnavailable }}</p>
            <form id="plate-admission-form" class="flex flex-col gap-2" aria-labelledby="admission-title"
              @submit.prevent="requestAdmission('APPROVED')" @input="admissionFormError = ''">
              <label for="admission-reason">출입 사유 *</label>
              <textarea id="admission-reason" v-model.trim="admissionDraft.reason" name="reason"
                class="hub-plate__certificate-input" aria-label="출입 사유" maxlength="255" required
                :disabled="!canRequestAdmission" />
              <InlineFeedback :message="admissionFormError" />
            </form>
            <p class="hub-plate__admission-note">
              <template v-if="admission?.decision === 'REJECTED'">출입이 거부되어 소독필증을 발급할 수 없습니다.</template>
              <template v-else-if="entryResult === 'NOT_ENTERED'">미진입 방문은 소독필증을 발급할 수 없습니다.</template>
              <template v-else>출입 승인 후 소독필증을 작성하고 발급할 수 있습니다.</template>
            </p>
          </section>
        </section>

        <form
          ref="certificateForm"
          class="vehicle-register__card hub-plate__certificate"
          aria-labelledby="plate-certificate-title"
          @submit.prevent="issueCurrentCertificate"
        >
          <header class="gps-panel__header">
            <h2 id="plate-certificate-title">
              <ClipboardList aria-hidden="true" />소독필증 작성
            </h2>
            <!-- 발급과 출력 버튼을 오른쪽 그룹으로 묶어 제목과 시선 흐름을 분리합니다. -->
            <div class="hub-plate__certificate-actions">
              <ApiQueryStatus :pending="writing" label="소독필증 작업 처리 중" />
              <span
                class="vehicle-register__badge"
                :class="{ 'hub-plate__badge--danger': certificateStatus !== '유효' }"
                role="status"
              >{{ certificateStatus }}</span>
              <button
                class="gps-panel__button hub-plate__issue"
                type="submit"
                :disabled="!canIssue"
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
            notice=""
          >
            <!-- 미등록 차량만 성명·연락처를 직접 작성하며 출입 승인 시 입력할 수 있습니다. -->
            <template v-if="requiresAdmission && !completed" #name>
              <input
                v-model.trim="manualDetails.name"
                class="hub-plate__certificate-input"
                aria-label="성명"
                placeholder="성명 입력"
                maxlength="50"
                pattern=".*\S.*"
                required
                :disabled="!canIssue"
              />
            </template>
            <template v-if="requiresAdmission && !completed" #phone>
              <!-- 연락처는 기존 관리자 전화번호 입력 양식처럼 숫자에 하이픈을 자동으로 넣습니다. -->
              <input
                :value="manualDetails.phone"
                type="tel"
                inputmode="numeric"
                class="hub-plate__certificate-input"
                aria-label="연락처"
                placeholder="연락처 입력"
                maxlength="13"
                required
                :disabled="!canIssue"
                @input="manualDetails.phone = updateAdminPhoneInput($event)"
              />
            </template>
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
            <template v-if="selected && !completed" #route>
              <!-- 등록 차량과 출입 승인된 미등록 차량은 필증에서 등록된 도착지를 선택합니다. -->
              <div class="flex flex-wrap items-center gap-2" role="group" aria-label="차량 이동 경로">
                <span>{{ props.facility || '—' }}</span>
                <span aria-hidden="true">→</span>
                <select
                  v-model="destinationFacilityId"
                  class="hub-plate__certificate-input min-w-0 flex-1"
                  aria-label="도착지"
                  required
                  :disabled="!canIssue || destinations.pending.value"
                >
                  <option value="" disabled>{{ destinations.pending.value ? '불러오는 중…' : '도착지 선택' }}</option>
                  <option v-if="destinationFacilityId && !destinationName" :value="destinationFacilityId" disabled>
                    {{ plannedDestination?.routeTo || '등록된 도착지' }}{{ destinations.pending.value ? '' : ' (선택 불가)' }}
                  </option>
                  <option v-for="site in destinationOptions" :key="site.facilityId" :value="site.facilityId">
                    {{ site.facilityName }}
                  </option>
                </select>
                <ApiQueryStatus :pending="false" :error="destinations.error.value" @retry="destinations.retry" />
                <span v-if="!demoMode && !destinations.pending.value && !destinations.error.value && !destinationOptions.length">
                  선택할 수 있는 축산관계시설이 없습니다.
                </span>
              </div>
            </template>
            <template v-if="selected && !completed" #treatment>
              <!-- 소독지역과 같은 공통 체크박스 배치를 사용하며 독립적으로 여러 소독내용을 선택합니다. -->
              <div class="hub-plate__region-field" role="group" aria-label="소독내용">
                <label v-for="option in TREATMENT_OPTIONS.slice(0, -1)" :key="option">
                  <input
                    v-model="treatments"
                    type="checkbox"
                    :value="option"
                    :required="option === TREATMENT_OPTIONS[0] && !treatments.length"
                    :disabled="!canIssue"
                  />{{ option }}
                </label>
                <!-- 기타 소독과 입력칸을 묶어 줄바꿈되더라도 서로 떨어지지 않도록 합니다. -->
                <div class="hub-plate__other-treatment">
                  <label>
                    <input v-model="treatments" type="checkbox" :value="OTHER_TREATMENT" :disabled="!canIssue" />{{ OTHER_TREATMENT }}
                  </label>
                  <input
                    v-model.trim="otherTreatment"
                    class="hub-plate__certificate-input"
                    aria-label="기타 소독 내용"
                    placeholder="내용 입력"
                    maxlength="100"
                    pattern=".*\S.*"
                    :required="treatments.includes(OTHER_TREATMENT)"
                    :disabled="!canIssue || !treatments.includes(OTHER_TREATMENT)"
                  />
                </div>
              </div>
            </template>
            <template v-if="!completed" #region>
              <!-- 작성할 때는 선택 항목만 보여 주고 발급 후에는 필증의 저장된 소독지역을 표시합니다. -->
              <div class="hub-plate__region-field" role="group" aria-label="소독지역">
                <label v-for="region in DISINFECTION_ZONE_OPTIONS" :key="region">
                  <input
                    v-model="edit.regions"
                    type="checkbox"
                    :value="region"
                    :disabled="!canIssue"
                  />{{ region }}
                </label>
                <input
                  v-model.trim="edit.region"
                  class="hub-plate__certificate-input"
                  aria-label="기타 소독지역"
                  placeholder="기타 내용 입력"
                  :required="edit.regions.includes('기타')"
                  pattern=".*\S.*"
                  :maxlength="regionNameLimit"
                  :disabled="!canIssue || !edit.regions.includes('기타')"
                />
              </div>
            </template>
          </DisinfectionCertificate>
        </form>
      </div>
    </div>
    <AppConfirmDialog
      :model-value="Boolean(pendingAdmission)"
      :title="pendingAdmission?.decision === 'REJECTED' ? '출입 거부 확인' : '출입 승인 확인'"
      :confirm-text="pendingAdmission?.decision === 'REJECTED' ? '거부' : '승인'"
      :busy="admissionBusy"
      :error="admissionError"
      @cancel="pendingAdmission = null"
      @confirm="confirmAdmission"
    >
      <p>{{ pendingAdmission?.plateNumber }} 차량의 출입을 {{ pendingAdmission?.decision === 'REJECTED' ? '거부' : '승인' }}하시겠습니까?</p>
      <p>출입 사유: {{ pendingAdmission?.reason }}</p>
    </AppConfirmDialog>
    <HubCertificateIssueDialog ref="issueDialog" @issued="applyIssuedCertificate" />
  </div>
</template>
