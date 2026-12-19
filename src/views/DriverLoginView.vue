<!-- 운전자 로그인 관련 화면 -->

<script setup>
import { ChevronDown } from 'lucide-vue-next'
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import AuthBrand from '../components/AuthBrand.vue'
import PassIdentityPanel from '../components/PassIdentityPanel.vue'
import DisinfectionCertificate from '../components/DisinfectionCertificate.vue'
import { createDriverDemoApi } from '../api/driverDemoApi.js'
import DriverVehicleCard from '../components/DriverVehicleCard.vue'
import DriverTravelPlan from '../components/DriverTravelPlan.vue'
import ApiQueryStatus from '../components/ApiQueryStatus.vue'
import InlineFeedback from '../components/InlineFeedback.vue';
import SessionLoading from '../components/SessionLoading.vue'
import { requestDriverIdentity, verifyDriverIdentity } from '../api/auth.js'
import { apiMessage, hasStoredSession, isDemoMode, logout, restoreSession } from '../api/client.js'
import { loadDriverCertificate, loadDriverCertificates, loadDriverVehicles, registerDriverVehicle } from '../api/driver.js'
import { consumePortOneRedirect, portOneConfigured, startPortOne, useMockIdentity } from '../api/portone.js'
import { loadAllPages, vehicleTypes } from '../api/operations.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import { showToast } from '../utils/feedback.js';

const demoMode = isDemoMode()
// 화면 상태 이름과 제목을 연결합니다. 같은 경로에서 screen 값에 따라 다른 단계가 열립니다.
const TITLES = {
  home: '운전자 서비스 조회',
  pass: demoMode ? 'PASS 본인인증' : '운전자 본인인증',
  certificate: '내 소독필증',
  history: '발급 이력 조회',
  vehicles: '내 차량 관리',
  travel: '이동경로 사전 등록',
  register: '차량 등록',
  complete: demoMode ? '등록 신청 완료' : '차량 등록 완료',
}
const types = demoMode
  ? ['가축 운반차량', '사료 운반차량', '기타 차량'].map((label) => [label, label])
  : Object.entries(vehicleTypes)
const busy = ref(false)
// 기존 탭에서 세션과 등록 차량을 읽는 동안에는 서비스 선택 대신 로딩 아이콘을 표시합니다.
const restoring = ref(!demoMode && hasStoredSession('driver'))
const authenticated = ref(false)
// 첫 화면은 서비스 선택입니다. heading은 단계 이동 후 포커스를 받을 제목 요소입니다.
const screen = ref('home')
const heading = ref(null)
// 소독필증 조회와 차량 등록 중 사용자가 인증 전에 선택한 작업을 기억합니다.
const target = ref({ action: 'certificate', back: 'home', plate: '' })
// 같은 등록·상세 화면을 여러 곳에서 열 수 있어, 뒤로 또는 닫기를 눌렀을 때 돌아갈 위치를 기억합니다.
const fromVehicles = ref(false)
// 월을 선택하면 해당 월 기록만 남깁니다. 비어 있으면 선택된 차량의 전체 이력을 보여줍니다.
const historyFrom = ref('certificate')
// 이력에서 특정 필증을 골랐다면 그 항목을, 처음 조회했다면 가장 최근 항목을 표시합니다.
const certificateFrom = ref('home')
const viewingHistoryRecord = ref(false)
// 차량·이력 선택값과 월 필터는 화면이 그려지는 동안 유지됩니다.
const selectedVehicle = ref('')
const selectedRecord = ref('')
const month = ref('')
const submittedPlate = ref('')
const plateError = ref('');
// 입력 중인 차량 정보입니다. v-model로 입력값과 연결하며, 폼을 다시 열 때 초기화합니다.
const draft = reactive({
  plate: '',
  type: types[0][0],
  owner: '',
  company: '',
  consent: false,
})
const api = demoMode ? createDriverDemoApi() : null
// 차량 목록은 인증을 완료한 뒤 조회하고, 등록 후 다시 읽습니다.
const vehicles = ref([])
const activeVehicle = computed(() => vehicles.value.find((vehicle) => vehicle.plate === selectedVehicle.value) ?? vehicles.value[0])
const certificateList = useApiQuery(() => {
  if (demoMode || !activeVehicle.value || screen.value !== 'certificate' || selectedRecord.value) return null
  return { vehicleId: activeVehicle.value.id, page: 0, size: 1 }
}, loadDriverCertificates)
// 이력에 있는 월을 기존 기간 선택 상자에 채웁니다.
const historyList = useApiQuery(() => !demoMode && activeVehicle.value && screen.value === 'history' && ({
  vehicleId: activeVehicle.value.id,
}), (params, signal) => loadAllPages(loadDriverCertificates, params, signal))
const detail = useApiQuery(
  () => !demoMode && screen.value === 'certificate' && (selectedRecord.value || certificateList.data.value?.items[0]?.id),
  loadDriverCertificate,
)
const records = computed(() =>
  demoMode ? api.listCertificates(selectedVehicle.value || vehicles.value[0]?.plate) : historyList.data.value?.items ?? [],
)
const history = computed(() => records.value.filter((record) => !month.value || record.month === month.value))
const periods = computed(() => demoMode ? ['2026.12', '2026.11'] :
  [...new Set(records.value.map((record) => record.month).filter(Boolean))].sort().reverse())
function periodLabel(period) {
  const [year, number] = period.split(/[.-]/)
  return `${year}년 ${Number(number)}월`
}
// 목록의 요약 정보와 별도로, 현재 선택한 필증의 상세를 조회합니다.
const certificate = computed(() => {
  if (!demoMode) return detail.data.value
  const record = selectedRecord.value
    ? records.value.find((item) => item.id === selectedRecord.value)
    : records.value[0]
  return record ? api.getCertificate(record.id) : null
})
// 조회한 상세값을 공통 양식의 항목에 맞춰 전달합니다.
const certificateDetails = computed(() => {
  const record = certificate.value
  if (!record) return null
  return {
    name: record.name,
    plate: record.plate,
    phone: record.phone,
    purpose: record.type,
    route: record.route,
    facility: record.site,
    date: record.date,
    treatment: record.treatment,
    region: record.city,
    completion: '완료',
  }
})

// 단계가 바뀌면 이전 안내를 지웁니다. 새 제목이 그려진 다음 포커스를 이동합니다.
async function show(next) {
  screen.value = next
  plateError.value = '';
  await nextTick()
  heading.value?.focus()
}

// 진입 위치를 기억하고, 이전 입력값이 다음 신청에 남지 않도록 폼을 비웁니다.
function openRegistration(backToVehicles = false) {
  fromVehicles.value = backToVehicles
  Object.assign(draft, {
    plate: '',
    type: types[0][0],
    owner: '',
    company: '',
    consent: false,
  })
  show('register')
}

// 조회할 차량과 돌아갈 위치를 설정합니다. 새 차량을 열 때는 이전에 고른 필증을 해제합니다.
function openCertificate(plate = '', back = 'home') {
  selectedVehicle.value = plate || (demoMode ? '' : vehicles.value[0]?.plate ?? '')
  selectedRecord.value = ''
  certificateFrom.value = back
  viewingHistoryRecord.value = false
  show('certificate')
}

// 재진입에도 검증 결과를 서버에 확인한 다음 계정의 차량을 읽습니다.
function openRequestedService() {
  const { action, back, plate } = target.value
  if (action === 'register') openRegistration(back === 'vehicles')
  else if (action === 'travel') show('travel')
  else if (action === 'history') openHistory(back, plate)
  else openCertificate(plate, back)
}

const identityRetryMessage = '본인인증이 완료되지 않았습니다. 다시 시도해 주세요.'

function identityErrorMessage(error) {
  switch (error.response?.data?.code) {
    case 'IDENTITY_VERIFICATION_EXPIRED':
      return '본인인증 요청이 만료되었습니다. 다시 시작해 주세요.'
    case 'IDENTITY_VERIFICATION_NOT_FOUND':
    case 'IDENTITY_VERIFICATION_FAILED':
      return identityRetryMessage
    case 'EXTERNAL_AUTH_ERROR':
      return '본인인증 서버에 연결하지 못했습니다. 잠시 후 다시 시도해 주세요.'
    default:
      return apiMessage(error, '본인인증을 완료하지 못했습니다. 다시 시도해 주세요.')
  }
}

async function completePass() {
  if (busy.value) return
  if (demoMode) {
    vehicles.value = api.listVehicles()
    openRequestedService()
    return
  }
  if (!useMockIdentity && !portOneConfigured) {
    showToast('본인인증 서비스를 이용할 수 없습니다. 관리자에게 문의해 주세요.', 'error');
    return
  }
  if (!window.crypto?.randomUUID) {
    showToast('본인인증은 보안 연결이 필요합니다. HTTPS 주소에서 다시 시도해 주세요.', 'warning');
    return
  }
  busy.value = true
  try {
    const serviceTypes = { register: 'VEHICLE_REGISTER', travel: 'TRAVEL_PLAN' }
    const request = await requestDriverIdentity(serviceTypes[target.value.action] ?? 'CERTIFICATE')
    if (!useMockIdentity) {
      let completed
      try {
        completed = await startPortOne(request, target.value.action)
      } catch {
        showToast('본인인증 창을 열지 못했습니다. 연결 상태와 팝업 설정을 확인해 주세요.', 'error');
        return
      }
      if (completed === undefined) return
      if (!completed) {
        showToast(identityRetryMessage, 'warning');
        return
      }
    }
    await finishIdentity(request.authRequestId)
  } catch (error) {
    showToast(identityErrorMessage(error), 'error');
  } finally {
    busy.value = false
  }
}

async function finishIdentity(id) {
  await verifyDriverIdentity(id)
  vehicles.value = await loadDriverVehicles()
  authenticated.value = true
  openRequestedService()
}

// 모바일에서 인증 창을 나갔다가 돌아오면 같은 인증 요청인지 확인한 뒤 작업 화면을 복원합니다.
onMounted(async () => {
  if (demoMode) return
  try {
    busy.value = true
    const returned = useMockIdentity ? undefined : consumePortOneRedirect()
    if (returned === undefined) {
      if (restoring.value && await restoreSession('driver')) {
        vehicles.value = await loadDriverVehicles()
        authenticated.value = true
      }
      return
    }
    if (!returned) {
      showToast(identityRetryMessage, 'warning');
      return
    }
    target.value = { action: returned.action, back: 'home', plate: '' }
    await show('pass')
    if (!returned.completed) {
      // 인증 단계는 유지하고, 복귀한 외부 인증의 결과를 토스트로 알립니다.
      showToast(identityRetryMessage, 'warning');
      return
    }
    await finishIdentity(returned.id)
  } catch (error) {
    showToast(identityErrorMessage(error), 'error');
  } finally {
    restoring.value = false
    busy.value = false
  }
})

async function signOutDriver() {
  if (busy.value) return
  busy.value = true
  authenticated.value = false
  vehicles.value = []
  selectedVehicle.value = ''
  selectedRecord.value = ''
  await show('home')
  try {
    await logout('driver')
  } catch {
    showToast('서버 로그아웃을 확인하지 못했습니다.', 'warning');
  } finally {
    busy.value = false
  }
}

// 새 조회나 등록을 시작할 때마다 인증 화면을 엽니다. 닫으면 작업을 선택했던 화면으로 돌아갑니다.
function startService(action, plate = '') {
  target.value = { action, back: screen.value, plate }
  if (!demoMode && authenticated.value) {
    openRequestedService()
    return
  }
  show('pass')
}

// 상세에서 이력으로 복귀하는 경우 기존 월 필터와 돌아갈 위치를 유지합니다.
function openHistory(back, plate = selectedVehicle.value) {
  if (viewingHistoryRecord.value) {
    show('history')
    return
  }
  historyFrom.value = back
  selectedVehicle.value = plate
  month.value = ''
  show('history')
}

// 이력 항목의 번호로 필증을 찾고, 닫기 버튼이 이력 화면으로 돌아가도록 기록합니다.
function selectRecord(id) {
  selectedRecord.value = id
  viewingHistoryRecord.value = true
  show('certificate')
}

// 이력 선택을 해제한 뒤 이력에 들어오기 직전 화면으로 돌아갑니다.
function closeHistory() {
  viewingHistoryRecord.value = false
  selectedRecord.value = ''
  show(historyFrom.value)
}

// 한글 조합이 끝난 뒤 지역명과 뒷번호 앞에 공백을 넣고, 커서는 원래 글자 뒤에 둡니다.
function updatePlate(event) {
  if (event.isComposing) return
  const input = event.target
  const compact = input.value.replace(/\s/g, '')
  const parts = /^([가-힣]*)(\d{1,3})([가-힣]?)(\d{0,4})$/.exec(compact)
  const formatted = parts && (parts[3] || !parts[4])
    ? [parts[1], parts[2] + parts[3], parts[4]].filter(Boolean).join(' ')
    : input.value

  if (input.value !== formatted) {
    const charactersBeforeCursor = input.value.slice(0, input.selectionStart).replace(/\s/g, '').length
    const previousCharacter = [...formatted.matchAll(/\S/g)][charactersBeforeCursor - 1]
    const cursor = previousCharacter ? previousCharacter.index + 1 : 0
    input.value = formatted
    input.setSelectionRange(cursor, cursor)
  }
  draft.plate = formatted
}

// 등록 시 공백을 제거하고 완성된 차량번호 형식과 중복 여부를 검사합니다.
async function registerVehicle() {
  if (busy.value) return
  const compact = draft.plate.replace(/\s/g, '')
  const parts = /^([가-힣]*)(\d{2,3}[가-힣])(\d{4})$/.exec(compact)
  if (!parts) {
    plateError.value = '안내된 형식으로 차량번호를 입력해 주세요.';
    return
  }
  // 지역명과 숫자 부분을 문자열로 유지해 앞자리 0이 사라지지 않게 합니다.
  const plate = parts.slice(1).filter(Boolean).join(' ')
  if (!demoMode) {
    busy.value = true
    plateError.value = '';
    try {
      const saved = await registerDriverVehicle({
        plateNumber: plate, vehicleType: draft.type, companyName: draft.company || null,
        ownershipType: draft.owner === 'self' ? 'SELF' : 'COMPANY_OR_OTHER', privacyConsent: draft.consent,
      })
      // 등록 응답에 새 ID가 있으므로 목록 재요청 실패를 등록 실패로 표시하지 않습니다.
      vehicles.value = [...vehicles.value, { id: saved.vehicleId, plate: saved.plateNumber,
        type: vehicleTypes[saved.vehicleType], status: '등록' }]
      submittedPlate.value = saved.plateNumber
      await show('complete')
      // 완료 화면에는 등록한 차량과 다음 작업을 표시하고, 성공 안내는 공통 토스트로 전달합니다.
      showToast('차량이 등록되었습니다.');
    } catch (error) {
      if (error.response?.status === 409) plateError.value = '이미 등록된 차량입니다.';
      else showToast(apiMessage(error, '차량을 등록하지 못했습니다. 입력값을 확인해 주세요.'), 'error');
    } finally {
      busy.value = false
    }
    return
  }
  if (api.checkVehicle(plate).registered) {
    plateError.value = '이미 등록했거나 등록 신청 중인 차량입니다.';
    return
  }
  // 중복 확인을 통과하면 명세의 등록 요청에 해당하는 데이터를 보내고, 차량 목록을 다시 읽습니다.
  api.registerVehicle({
    plateNumber: plate,
    type: draft.type,
    owner: draft.owner,
    company: draft.company,
    consent: draft.consent,
  })
  vehicles.value = api.listVehicles()
  submittedPlate.value = plate
  await show('complete');
  showToast('차량 등록 신청이 완료되었습니다.');
}
</script>

<template>
  <SessionLoading v-if="restoring" />
  <main v-else class="admin-auth driver-auth">
    <section
      class="admin-auth__panel driver-panel"
      :class="'driver-panel--' + screen"
      aria-labelledby="driver-heading"
    >
      <!-- 화면 단계와 관계없이 카드 상단에 공통 로고를 표시합니다. -->
      <AuthBrand />
      <h1 id="driver-heading" ref="heading" tabindex="-1">{{ TITLES[screen] }}</h1>

      <!-- 서비스 선택 후 본인인증은 관리자와 같은 공통 화면을 사용합니다. -->
      <template v-if="screen === 'home'">
        <div class="driver-intro">
          <span class="driver-shield" aria-hidden="true">
            <svg
              viewBox="0 0 48 48"
              width="48"
              height="48"
              fill="none"
              stroke="currentColor"
              stroke-width="5"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <path d="M24 3 42 11v12c0 10-7 18-18 22C13 41 6 33 6 23V11Z" />
              <path d="m17 25 5 5 8-11" />
            </svg>
          </span>
          <h2>운전자 서비스</h2>
          <p>이용하실 서비스를 선택해주세요</p>
        </div>
        <div class="driver-intro__actions">
          <button class="admin-auth__action" :disabled="busy" @click="startService('certificate')">
            소독필증 조회 &gt;
          </button>
          <button
            class="admin-auth__action admin-auth__action--secondary"
            :disabled="busy"
            @click="startService('register')"
          >
            차량 등록 &gt;
          </button>
          <button
            class="admin-auth__action admin-auth__action--secondary"
            :disabled="busy"
            @click="startService('travel')"
          >
            이동경로 사전 등록 &gt;
          </button>
        </div>
        <button v-if="authenticated" class="admin-auth__back" :disabled="busy" @click="signOutDriver">로그아웃</button>
        <p class="driver-note">회원가입 없이 이용하실 수 있습니다.</p>
      </template>

      <PassIdentityPanel
        v-else-if="screen === 'pass'"
        :busy="busy"
        :mock="demoMode || useMockIdentity"
        @complete="completePass"
        @close="show(target.back)"
      />

      <DriverTravelPlan
        v-else-if="screen === 'travel'"
        :vehicles="vehicles"
        :demo-api="api"
        @register="startService('register')"
        @close="show('home')"
      />

      <!-- required가 필수 항목 입력을 검사합니다. submit.prevent로 페이지 이동 없이 신청을 처리합니다. -->
      <template v-else-if="screen === 'register'">
        <form class="admin-auth__identity driver-registration" @submit.prevent="registerVehicle">
          <label class="admin-auth__field"
            >차량번호 *
            <input
              id="driver-plate"
              :value="draft.plate"
              placeholder="차량번호를 입력해 주세요."
              :aria-describedby="plateError ? 'driver-plate-hint driver-plate-error' : 'driver-plate-hint'"
              :aria-invalid="Boolean(plateError) || undefined"
              required
              @input="plateError = ''; updatePlate($event)"
              @compositionend="updatePlate"
            />
            <small id="driver-plate-hint">
              지역명이 있으면 함께 입력해 주세요. 예: 12가 3456, 012가 3456, 서울 12가 3456
            </small>
          </label>
          <InlineFeedback id="driver-plate-error" :message="plateError" />
          <label class="admin-auth__field"
            >차량 유형 *
            <span class="driver-registration__type">
              <select v-model="draft.type" required>
                <option v-for="[value, label] in types" :key="value" :value="value">{{ label }}</option>
              </select>
              <ChevronDown class="driver-registration__type-arrow" :size="18" aria-hidden="true" />
            </span>
          </label>
          <fieldset>
            <legend>차량 명의 *</legend>
            <label class="admin-auth__choice">
              <input v-model="draft.owner" type="radio" name="owner" value="self" required />본인
              명의
            </label>
            <label class="admin-auth__choice">
              <input v-model="draft.owner" type="radio" name="owner" value="other" required />업체
              및 타인 명의
            </label>
          </fieldset>
          <label class="admin-auth__field"
            >소속 업체 (선택)
            <input
              v-model.trim="draft.company"
              autocomplete="organization"
              placeholder="업체명을 입력해 주세요."
            />
          </label>
          <label class="admin-auth__choice">
            <input v-model="draft.consent" type="checkbox" required />개인정보 수집 및 이용에
            동의합니다.
          </label>
          <button class="admin-auth__action" :disabled="busy">등록 정보 확인</button>
        </form>
        <button class="admin-auth__back" :disabled="busy" @click="show(target.back === 'travel' ? 'travel' : fromVehicles ? 'vehicles' : 'home')">
          뒤로
        </button>
      </template>

      <!-- 방금 신청한 차량번호를 확인하고 내 차량 관리로 이동할 수 있습니다. -->
      <template v-else-if="screen === 'complete'">
        <div class="admin-auth__result driver-complete">
          <span class="admin-auth__check" aria-hidden="true">✓</span>
          <p v-if="demoMode" class="driver-note">등록 확인후 해당차량의<br />소독필증을 조회할 수 있습니다.</p>
        </div>
        <div class="admin-auth__masked driver-plate">
          <span>신청 차량번호</span><strong>{{ submittedPlate }}</strong>
        </div>
        <button class="admin-auth__action" @click="show('vehicles')">내 차량 관리</button>
        <button v-if="target.back === 'travel'" class="admin-auth__action admin-auth__action--secondary"
          @click="show('travel')">이동경로 등록으로 돌아가기</button>
      </template>

      <!-- 차량번호를 각 카드의 고유 key로 사용합니다. 카드가 보낸 이벤트는 이 화면에서 처리합니다. -->
      <template v-else-if="screen === 'vehicles'">
        <h2 class="driver-vehicles__title">등록 차량</h2>
        <div class="driver-vehicles__list">
          <DriverVehicleCard
            v-for="vehicle in vehicles"
            :key="vehicle.plate"
            :vehicle="vehicle"
            @certificate="startService('certificate', vehicle.plate)"
            @history="startService('history', vehicle.plate)"
          />
        </div>
        <div class="driver-vehicles__footer">
          <button class="admin-auth__action" @click="startService('register')">
            + 차량 추가 등록
          </button>
          <button class="admin-auth__back" @click="show('home')">운전자 서비스로</button>
        </div>
      </template>

      <!-- 필증이 있는 경우에만 상세 표를 그리고, 행 제목의 scope로 값과 제목을 연결합니다. -->
      <template v-else-if="screen === 'certificate'">
        <label class="admin-auth__field driver-certificate__select"
          >차량 선택
          <span class="driver-registration__type">
            <select v-model="selectedVehicle" @change="selectedRecord = ''">
              <option value="" disabled>차량 조회</option>
              <option v-for="vehicle in vehicles" :key="vehicle.plate">{{ vehicle.plate }}</option>
            </select>
            <ChevronDown class="driver-registration__type-arrow" :size="18" aria-hidden="true" />
          </span>
        </label>
        <DisinfectionCertificate
          v-if="certificate"
          :serial="certificate.number ?? certificate.id"
          :details="certificateDetails"
        />
        <ApiQueryStatus v-else-if="certificateList.pending.value || certificateList.error.value"
          :pending="certificateList.pending.value" :error="certificateList.error.value" @retry="certificateList.retry" />
        <ApiQueryStatus v-else-if="detail.pending.value || detail.error.value"
          :pending="detail.pending.value" :error="detail.error.value" @retry="detail.retry" />
        <p v-else class="admin-auth__message" role="status">
          이 차량의 발급된 소독필증이 없습니다.
        </p>
        <div class="driver-certificate__actions">
          <button class="admin-auth__action" @click="openHistory('certificate')">
            이전 소독필증 보기
          </button>
          <button
            class="admin-auth__action admin-auth__action--secondary"
            @click="show(viewingHistoryRecord ? 'history' : certificateFrom)"
          >
            닫기
          </button>
        </div>
      </template>

      <!-- 월을 바꾸면 계산된 이력 목록이 갱신됩니다. 각 행은 해당 필증을 여는 버튼입니다. -->
      <template v-else>
        <label class="admin-auth__field driver-history__select"
          >조회 기간
          <span class="driver-registration__type">
            <select v-model="month">
              <option value="">기간 선택</option>
              <option v-for="period in periods" :key="period" :value="period">{{ periodLabel(period) }}</option>
            </select>
            <ChevronDown class="driver-registration__type-arrow" :size="18" aria-hidden="true" />
          </span>
        </label>
        <button
          v-for="record in history"
          :key="record.id"
          class="driver-history__record"
          @click="selectRecord(record.id)"
        >
          <span>{{ record.date }}</span><span class="driver-badge">발급 완료</span>
          <span class="driver-history__site">{{ record.site }}</span><span aria-hidden="true"
            >›</span
          >
        </button>
        <ApiQueryStatus v-if="historyList.pending.value || historyList.error.value"
          :pending="historyList.pending.value" :error="historyList.error.value" @retry="historyList.retry" />
        <p v-else-if="!history.length" class="admin-auth__message" role="status">
          선택한 기간의 발급 이력이 없습니다.
        </p>
        <button class="admin-auth__back" @click="closeHistory">뒤로</button>
      </template>
      <!-- 인증·등록·로그아웃 처리와 화면 조회에는 같은 GIF를 사용합니다. -->
      <ApiQueryStatus :pending="busy" label="운전자 요청 처리 중" />
    </section>
  </main>
</template>
