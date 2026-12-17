<!-- 관리자/지역거점 소독시설관리자 로그인 화면 -->

<script setup>
import { Eye, EyeOff } from 'lucide-vue-next'
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import AuthBrand from '../components/AuthBrand.vue'
import SessionLoading from '../components/SessionLoading.vue'
import ApiQueryStatus from '../components/ApiQueryStatus.vue';
import InlineFeedback from '../components/InlineFeedback.vue';
import { showToast } from '../utils/feedback.js';
import { ADMIN_DEMO_LOGINS, createAdminDemoAuth } from '../api/adminDemoAuth.js'
import { CONSOLE_MENU_KEY } from '../api/consoleMenus.js'
import { loginAdmin, restoreAdminLogin, sendSms, findAdminId, verifyReset, confirmReset } from '../api/auth.js'
import { apiMessage, hasStoredSession, isDemoMode, logout } from '../api/client.js'
import AdminConsole from '../layouts/AdminConsole.vue'

// 관리자 유형은 회원가입과 계정 복구에서 공통으로 사용합니다. 인증 번호는 시연용 고정 값입니다.
const ROLES = ['정부 관리자', '거점소독시설 관리자']
const DEMO_CODE = '123456'
const SAVED_ID_KEY = 'admin-login.saved-id'
// screen에 저장된 화면 이름을 한글 제목과 연결합니다.
const TITLES = {
  login: '로그인',
  signup: '회원가입',
  find: '아이디 찾기',
  found: '아이디 찾기',
  reset: '비밀번호 재설정',
  change: '비밀번호 재설정',
  changed: '비밀번호 재설정',
  dashboard: '관리자 대시보드',
}

const demoMode = isDemoMode()
const auth = demoMode ? createAdminDemoAuth() : null
const submitting = ref(false)
const restoring = ref(!demoMode && hasStoredSession('admin'))
const verificationId = ref('')
const resetToken = ref('')
const recoveredLoginId = ref('')
const roles = { '정부 관리자': 'CONTROL_ADMIN', '거점소독시설 관리자': 'HUB_ADMIN' }
// 아이디 저장을 선택한 경우 아이디만 복원합니다. 비밀번호는 브라우저에 저장하지 않습니다.
const savedId = localStorage.getItem(SAVED_ID_KEY) ?? ''
// reactive는 여러 입력값을 객체 하나로 묶고, v-model은 입력값과 객체 속성을 연결합니다.
const login = reactive({ id: savedId, password: '', remember: Boolean(savedId) })
const identity = reactive({ role: '', organization: '', name: '', phone: '', id: '', code: '' })
const password = ref('')
const confirmation = ref('')
// screen은 같은 URL에서 현재 표시할 단계입니다. heading은 실제 제목 요소를 가리킵니다.
const screen = ref('login')
const heading = ref(null)
// 로그인 오류와 그 밖의 안내를 나눠, 자격 증명이 맞지 않을 때만 빨간 오류를 표시합니다.
const invalidLogin = ref(false)
// 입력값은 유지하고, 입력란의 type만 바꿔 표시 여부를 전환합니다.
const isLoginPasswordVisible = ref(false)
const isSignupPasswordVisible = ref(false)
const message = ref('')
const checkedSignupId = ref('')
const signupIdMessage = ref('')
// 인증을 요청한 번호, 로그인한 계정, 복구로 확인한 계정을 각각 기록합니다.
const requestedPhone = ref('')
const account = ref(null)
const recoveredAccount = ref(null)
// computed는 의존하는 값이 바뀔 때 화면에서 쓸 값을 다시 계산합니다.
const isRecovery = computed(() => ['find', 'reset'].includes(screen.value))
const phone = computed(() => identity.phone.replaceAll('-', ''))
// 복구 결과에서는 아이디 앞부분만 보여주고 나머지를 별표 처리합니다.
const maskedId = computed(() => {
  if (!demoMode) return recoveredLoginId.value
  const id = recoveredAccount.value.id
  return id.slice(0, Math.min(5, id.length - 1)) + '***'
})

// 탭에 세션 기록이 있을 때만 복원합니다. 확인이 끝나면 대시보드 또는 로그인 화면 중 하나를 표시합니다.
onMounted(async () => {
  if (!restoring.value) return
  try {
    const restored = await restoreAdminLogin()
    if (restored) {
      account.value = restored
      await show('dashboard')
    }
  } catch (error) {
    showToast(apiMessage(error, '로그인 상태를 확인하지 못했습니다. 다시 로그인해 주세요.'), 'error');
  } finally {
    restoring.value = false
  }
})

// 이전 화면의 비밀번호와 안내를 비운 뒤 제목으로 포커스를 옮깁니다. nextTick은 새 화면이 그려지기를 기다립니다.
async function show(next) {
  screen.value = next
  message.value = ''
  invalidLogin.value = false
  login.password = ''
  isLoginPasswordVisible.value = false
  isSignupPasswordVisible.value = false
  password.value = ''
  confirmation.value = ''
  if (['signup', 'find', 'reset'].includes(next)) {
    Object.assign(identity, { role: '', organization: '', name: '', phone: '', id: '', code: '' })
    requestedPhone.value = ''
    verificationId.value = ''
    resetToken.value = ''
    clearSignupIdCheck()
  }
  await nextTick()
  heading.value?.focus()
}

// 시연용 기본 계정을 입력란에 채워 대소문자나 특수문자 입력 실수를 줄입니다.
function fillDemoLogin(demo) {
  login.id = demo.id
  login.password = demo.password
  isLoginPasswordVisible.value = false
  invalidLogin.value = false
}

// 서버가 반환한 역할로 콘솔을 엽니다. 요청 중에는 같은 로그인 폼을 다시 제출할 수 없습니다.
async function signIn() {
  if (submitting.value) return
  if (demoMode) {
    openConsole(auth.signIn(login.id, login.password))
    return
  }
  submitting.value = true
  message.value = ''
  invalidLogin.value = false
  try {
    openConsole(await loginAdmin(login.id, login.password))
  } catch (error) {
    invalidLogin.value = error.response?.status === 401
    // 자격 증명은 입력란에서 수정하고, 서버 요청 실패는 공통 토스트로 알립니다.
    if (!invalidLogin.value) showToast(apiMessage(error, '로그인하지 못했습니다. 잠시 후 다시 시도해 주세요.'), 'error');
  } finally {
    submitting.value = false
  }
}

function openConsole(match) {
  if (!match) {
    invalidLogin.value = true
    message.value = ''
    return
  }
  login.id = match.id
  if (login.remember) localStorage.setItem(SAVED_ID_KEY, login.id)
  else localStorage.removeItem(SAVED_ID_KEY)
  // 새 로그인은 항상 종합현황에서 시작하도록 이전 탭 메뉴 기록을 비웁니다.
  sessionStorage.removeItem(CONSOLE_MENU_KEY)
  account.value = match
  show('dashboard')
}

// 로그인 상태를 비웁니다. 로그인 화면에 돌아오면 저장해 둔 아이디만 다시 채웁니다.
async function signOut() {
  if (submitting.value) return
  submitting.value = true
  account.value = null
  login.id = localStorage.getItem(SAVED_ID_KEY) ?? ''
  await show('login')
  try {
    if (!demoMode) await logout('admin')
  } catch {
    showToast('서버 로그아웃을 확인하지 못했습니다.', 'warning');
  } finally {
    submitting.value = false
  }
}

// 하이픈을 제거한 번호가 010으로 시작하는 11자리인지 검사합니다.
function validatePhone() {
  if (/^010[0-9]{8}$/.test(phone.value)) return true
  message.value = '휴대전화 번호를 확인해 주세요.'
  return false
}

// 입력을 3-4-4자리로 표시하고, 중간을 수정할 때도 커서는 같은 숫자 뒤에 둡니다.
function updatePhone(event) {
  const input = event.target
  const digits = input.value.replace(/\D/g, '').slice(0, 11)
  const digitsBeforeCursor = input.value.slice(0, input.selectionStart).replace(/\D/g, '').length
  const formatted = [digits.slice(0, 3), digits.slice(3, 7), digits.slice(7)].filter(Boolean).join('-')
  if (input.value !== formatted) {
    const cursor = digitsBeforeCursor + Number(digitsBeforeCursor > 3) + Number(digitsBeforeCursor > 7)
    input.value = formatted
    input.setSelectionRange(cursor, cursor)
  }
  if (identity.phone === formatted) return
  identity.phone = formatted
  // 번호가 바뀌면 이전에 요청한 인증번호를 재사용할 수 없게 지웁니다.
  requestedPhone.value = ''
  verificationId.value = ''
  identity.code = ''
  message.value = ''
}

// SMS 요청에 성공한 번호와 인증 ID를 함께 보관합니다. 번호가 바뀌면 받은 ID를 사용하지 않습니다.
async function requestCode() {
  if (submitting.value || !validatePhone()) return
  if (!demoMode) {
    const requested = phone.value
    const step = screen.value
    submitting.value = true
    verificationId.value = ''
    identity.code = ''
    message.value = ''
    try {
      const sent = await sendSms(requested, step === 'find' ? 'FIND_ID' : 'RESET_PASSWORD')
      if (screen.value !== step || phone.value !== requested) return
      requestedPhone.value = requested
      verificationId.value = sent.verificationId
      showToast('인증번호를 보냈습니다. 문자로 받은 번호를 입력해 주세요.');
    } catch (error) {
      showToast(apiMessage(error, '인증번호를 보내지 못했습니다. 잠시 후 다시 시도해 주세요.'), 'error');
    } finally {
      submitting.value = false
    }
    return
  }
  requestedPhone.value = phone.value
  identity.code = ''
  // 시연용 인증번호도 요청 결과이므로 토스트로 알립니다. 다시 요청하면 같은 번호를 확인할 수 있습니다.
  showToast(`테스트 인증 번호는 ${DEMO_CODE}입니다.`, 'info');
}

// 요청한 번호와 인증 코드가 맞는지 먼저 확인한 뒤, 가입 정보와 일치하는 계정을 찾습니다.
async function verifyIdentity() {
  if (submitting.value) return
  if (!demoMode) {
    if (!verificationId.value || requestedPhone.value !== phone.value || !/^\d{6}$/.test(identity.code)) {
      message.value = '인증을 요청한 뒤 인증번호 6자리를 입력해 주세요.'
      return
    }
    const payload = {
      role: roles[identity.role], organizationName: identity.organization, userName: identity.name,
      phone: phone.value, verificationId: verificationId.value, verificationCode: identity.code,
    }
    submitting.value = true
    message.value = ''
    try {
      if (screen.value === 'find') {
        recoveredLoginId.value = (await findAdminId(payload)).maskedLoginId
        await show('found')
        showToast('등록된 아이디를 찾았습니다.');
      } else {
        resetToken.value = (await verifyReset({ ...payload, loginId: identity.id })).resetToken
        await show('change')
      }
    } catch (error) {
      message.value = apiMessage(error, '계정 정보를 확인하지 못했습니다. 입력값과 인증번호를 확인해 주세요.')
    } finally {
      submitting.value = false
    }
    return
  }
  if (
    !requestedPhone.value ||
    requestedPhone.value !== phone.value ||
    identity.code !== DEMO_CODE
  ) {
    message.value = '인증을 요청한 뒤 테스트 인증 번호를 입력해 주세요.'
    return
  }
  const match = auth.findAccount({
    id: screen.value === 'reset' ? identity.id : undefined,
    role: identity.role,
    organization: identity.organization,
    name: identity.name,
    phone: phone.value,
  })
  if (!match) {
    message.value = '입력한 정보와 일치하는 계정이 없습니다.'
    return
  }
  recoveredAccount.value = match
  const findingId = screen.value === 'find';
  await show(findingId ? 'found' : 'change');
  if (findingId) showToast('등록된 아이디를 찾았습니다.');
}

// 아이디가 바뀌면 이전 확인 결과를 지워 새 아이디로 다시 확인하도록 합니다.
function clearSignupIdCheck() {
  checkedSignupId.value = ''
  signupIdMessage.value = ''
}

function checkSignupId() {
  clearSignupIdCheck()
  const id = identity.id.trim()
  if (!id) {
    signupIdMessage.value = '아이디를 입력해 주세요.'
  } else if (auth.isIdTaken(id)) {
    signupIdMessage.value = '이미 사용 중인 아이디입니다.'
  } else {
    checkedSignupId.value = id
    // 중복 없는 경우의 확인 결과만 토스트로 알리고 고칠 값이 있으면 입력 옆에 남깁니다.
    showToast('사용할 수 있는 아이디입니다.');
  }
}

// 확인한 아이디로만 시연 계정을 만들고, 가입 시점에도 중복 여부를 검사합니다.
async function signUp() {
  const { id, role, organization, name } = identity
  if (!checkedSignupId.value || checkedSignupId.value !== id) {
    signupIdMessage.value = '아이디 중복확인을 해 주세요.'
    return
  }
  if (!validatePhone()) return
  if (
    !auth.signUp({ id, role, organization, name, phone: phone.value, password: password.value })
  ) {
    checkedSignupId.value = ''
    signupIdMessage.value = '이미 사용 중인 아이디입니다.'
    return
  }
  login.id = id
  await show('login')
  showToast('테스트 계정을 만들었습니다. 등록한 비밀번호로 로그인해 주세요.');
}

// 재설정에서는 두 입력값이 일치할 때만 새 비밀번호를 저장합니다.
async function changePassword() {
  if (submitting.value) return
  if (password.value !== confirmation.value) {
    message.value = '새 비밀번호와 확인 값이 일치하지 않습니다.'
    return
  }
  if (!demoMode) {
    submitting.value = true
    message.value = ''
    try {
      await confirmReset({ resetToken: resetToken.value, newPassword: password.value, newPasswordConfirm: confirmation.value })
      resetToken.value = ''
      login.id = identity.id
      await show('changed')
      // 본문에는 다음 로그인 동작을 두고 비밀번호 변경 결과는 공통 토스트로 알립니다.
      showToast('비밀번호가 변경되었습니다.');
    } catch (error) {
      message.value = apiMessage(error, '비밀번호를 변경하지 못했습니다. 인증과 비밀번호 조건을 확인해 주세요.')
    } finally {
      submitting.value = false
    }
    return
  }
  // 시연을 선택한 경우에만 브라우저 안의 테스트 계정을 바꿉니다.
  auth.changePassword(recoveredAccount.value.id, password.value)
  login.id = recoveredAccount.value.id
  await show('changed')
  showToast('비밀번호가 변경되었습니다.');
}
</script>

<template>
  <!-- 로그인 성공 시 계정을 콘솔에 전달합니다. 콘솔이 logout 이벤트를 보내면 로그인으로 돌아갑니다. -->
  <AdminConsole v-if="screen === 'dashboard'" :account="account" @logout="signOut" />
  <SessionLoading v-else-if="restoring" />
  <main v-else class="admin-auth">
    <section
      class="admin-auth__panel"
      :class="'admin-auth__panel--' + screen"
      aria-labelledby="admin-heading"
    >
      <!-- 화면 단계와 관계없이 카드 상단에 공통 로고를 표시합니다. -->
      <AuthBrand />
      <h1 id="admin-heading" ref="heading" tabindex="-1">{{ TITLES[screen] }}</h1>

      <!-- v-if와 v-else-if로 현재 단계 하나만 표시합니다. submit.prevent는 제출 시 페이지 새로고침을 막습니다. -->
      <template v-if="screen === 'login'">
        <p class="admin-auth__subtitle">정부 및 거점소독시설 관리자 로그인</p>
        <form class="admin-auth__login" @submit.prevent="signIn">
          <label class="admin-auth__field"
            >아이디
            <input
              v-model.trim="login.id"
              autocomplete="username"
              placeholder="아이디를 입력하세요."
              required
              :disabled="submitting"
              :aria-invalid="invalidLogin || undefined"
              :aria-describedby="invalidLogin ? 'admin-login-error' : undefined"
              @input="invalidLogin = false"
            />
          </label>
          <div class="admin-auth__field">
            <label for="admin-login-password">비밀번호</label>
            <div class="admin-auth__password">
              <input
                id="admin-login-password"
                v-model="login.password"
                :type="isLoginPasswordVisible ? 'text' : 'password'"
                autocomplete="current-password"
                placeholder="비밀번호를 입력하세요."
                required
                :disabled="submitting"
                :aria-invalid="invalidLogin || undefined"
                :aria-describedby="invalidLogin ? 'admin-login-error' : undefined"
                @input="invalidLogin = false"
              />
              <!-- type이 button이므로 보기 버튼을 눌러도 로그인 폼이 제출되지 않습니다. -->
              <button
                class="admin-auth__password-toggle"
                type="button"
                :aria-label="isLoginPasswordVisible ? '비밀번호 숨기기' : '비밀번호 보기'"
                aria-controls="admin-login-password"
                @click="isLoginPasswordVisible = !isLoginPasswordVisible"
              >
                <component
                  :is="isLoginPasswordVisible ? EyeOff : Eye"
                  :size="21"
                  aria-hidden="true"
                />
              </button>
            </div>
          </div>
          <InlineFeedback v-if="invalidLogin" id="admin-login-error" class="admin-auth__error"
            message="아이디 또는 비밀번호가 올바르지 않습니다." />
          <label class="admin-auth__choice admin-auth__remember">
            <input v-model="login.remember" type="checkbox" />아이디 저장
          </label>
          <button class="admin-auth__action" :disabled="submitting">로그인</button>
        </form>
        <nav class="admin-auth__links" aria-label="관리자 계정 메뉴">
          <button type="button" :disabled="submitting" @click="show('find')">아이디 찾기</button>
          <button type="button" :disabled="submitting" @click="show('reset')">비밀번호 재설정</button>
          <button v-if="demoMode" type="button" :disabled="submitting" @click="show('signup')">회원가입</button>
        </nav>
        <p class="admin-auth__note">관리자 계정 발급은 소속 기관에 문의해주세요</p>
        <!-- details는 브라우저가 접고 펼치는 동작을 제공해 기본 로그인 화면을 간결하게 유지합니다. -->
        <details v-if="demoMode" class="admin-auth__demo">
          <summary>테스트 계정 선택</summary>
          <div class="admin-auth__links">
            <button
              v-for="demo in ADMIN_DEMO_LOGINS"
              :key="demo.id"
              type="button"
              @click="fillDemoLogin(demo)"
            >
              {{ demo.label }}
            </button>
          </div>
        </details>
      </template>

      <!-- 서버 계정은 소속 기관이 발급합니다. 회원가입 시연은 별도의 시연 모드에서 열립니다. -->
      <template v-else-if="screen === 'signup' && !demoMode">
        <p class="admin-auth__subtitle">관리자 계정 발급은 소속 기관에 문의해 주세요.</p>
        <button class="admin-auth__back" type="button" @click="show('login')">로그인 화면으로</button>
      </template>

      <!-- 회원가입 시연과 계정 찾기는 공통 폼을 사용합니다. -->
      <template v-else-if="isRecovery || screen === 'signup'">
        <p class="admin-auth__subtitle">
          {{
            isRecovery
              ? '가입 또는 계정 발급 시 등록한 본인인증을 진행합니다.'
              : '테스트 관리자 계정을 등록합니다.'
          }}
        </p>
        <form
          class="admin-auth__identity"
          @submit.prevent="isRecovery ? verifyIdentity() : signUp()"
        >
          <fieldset>
            <legend>관리자 유형</legend>
            <label v-for="role in ROLES" :key="role" class="admin-auth__choice">
              <input v-model="identity.role" type="radio" name="role" :value="role" required />{{
                role
              }}
            </label>
          </fieldset>
          <label class="admin-auth__field"
            >소속 기관 / 시설명
            <input
              v-model.trim="identity.organization"
              autocomplete="organization"
              placeholder="소속 기관 또는 시설명"
              required
            />
          </label>
          <div class="admin-auth__name" :class="{ 'admin-auth__name--with-id': screen !== 'find' }">
            <label class="admin-auth__field"
              >성명
              <input
                v-model.trim="identity.name"
                autocomplete="name"
                placeholder="성명 입력"
                required
              />
            </label>
            <!-- 아이디 입력에 수정이 필요할 때만 중복 확인 오류를 입력란 옆에 남깁니다. -->
            <div v-if="screen === 'signup'" class="admin-auth__field">
              <label for="admin-signup-id">아이디</label>
              <div class="admin-auth__id-check">
                <input
                  id="admin-signup-id"
                  v-model.trim="identity.id"
                  autocomplete="username"
                  placeholder="아이디 입력"
                  :aria-describedby="signupIdMessage ? 'admin-signup-id-result' : undefined"
                  :aria-invalid="Boolean(signupIdMessage) || undefined"
                  required
                  @input="clearSignupIdCheck"
                />
                <button class="admin-auth__request" type="button" @click="checkSignupId">
                  중복확인
                </button>
              </div>
              <InlineFeedback id="admin-signup-id-result" class="admin-auth__id-result" :message="signupIdMessage" />
            </div>
            <label v-else-if="screen === 'reset'" class="admin-auth__field"
              >아이디
              <input
                v-model.trim="identity.id"
                autocomplete="username"
                placeholder="등록된 아이디"
                required
              />
            </label>
          </div>
          <div :class="{ 'admin-auth__verification': isRecovery }">
            <label class="admin-auth__field"
              >휴대전화 번호
              <input
                :value="identity.phone"
                type="tel"
                inputmode="numeric"
                autocomplete="tel-national"
                placeholder="010-1234-5678"
                required
                @input="updatePhone"
              />
            </label>
            <label v-if="isRecovery" class="admin-auth__field"
              >인증 번호
              <input
                v-model.trim="identity.code"
                autocomplete="one-time-code"
                inputmode="numeric"
                maxlength="6"
                placeholder="인증번호 6자리"
                required
              />
            </label>
            <button
              v-if="isRecovery"
              class="admin-auth__request"
              type="button"
              :disabled="submitting"
              @click="requestCode"
            >
              인증 요청
            </button>
          </div>
          <!-- 눈 버튼은 비밀번호 입력란의 표시 상태만 바꾸고 가입 폼은 제출하지 않습니다. -->
          <div v-if="screen === 'signup'" class="admin-auth__field">
            <label for="admin-signup-password">비밀번호</label>
            <div class="admin-auth__password">
              <input
                id="admin-signup-password"
                v-model="password"
                :type="isSignupPasswordVisible ? 'text' : 'password'"
                autocomplete="new-password"
                placeholder="비밀번호 입력"
                required
              />
              <button
                class="admin-auth__password-toggle"
                type="button"
                :aria-label="isSignupPasswordVisible ? '비밀번호 숨기기' : '비밀번호 보기'"
                aria-controls="admin-signup-password"
                @click="isSignupPasswordVisible = !isSignupPasswordVisible"
              >
                <component :is="isSignupPasswordVisible ? EyeOff : Eye" :size="21" aria-hidden="true" />
              </button>
            </div>
          </div>
          <InlineFeedback :message="message" />
          <button class="admin-auth__action" :disabled="submitting">
            {{ isRecovery ? '본인인증 및 확인' : '회원가입' }}
          </button>
        </form>
        <button class="admin-auth__back" type="button" :disabled="submitting" @click="show('login')">
          로그인 화면으로
        </button>
      </template>

      <!-- 아이디 찾기 화면에는 실제 조회한 마스킹 아이디와 다음 동작을 표시합니다. -->
      <template v-else-if="screen === 'found'">
        <div class="admin-auth__result">
          <span class="admin-auth__check" aria-hidden="true">✓</span>
          <p>아이디 찾기 결과</p>
        </div>
        <p class="admin-auth__masked">{{ maskedId }}</p>
        <div class="admin-auth__result-actions">
          <button class="admin-auth__action" type="button" @click="show('login')">로그인</button>
          <button
            class="admin-auth__action admin-auth__action--secondary"
            type="button"
            @click="show('reset')"
          >
            비밀번호 재설정
          </button>
        </div>
      </template>

      <!-- 계정이 확인된 뒤에만 새 비밀번호를 입력할 수 있습니다. -->
      <template v-else-if="screen === 'change'">
        <p class="admin-auth__subtitle">새로운 비밀번호를 설정해 주세요.</p>
        <form class="admin-auth__change" @submit.prevent="changePassword">
          <label class="admin-auth__field"
            >새 비밀번호
            <input
              v-model="password"
              type="password"
              autocomplete="new-password"
              placeholder="새 비밀번호 입력"
              required
            />
          </label>
          <label class="admin-auth__field"
            >새 비밀번호 확인
            <input
              v-model="confirmation"
              type="password"
              autocomplete="new-password"
              placeholder="새 비밀번호 재입력"
              required
            />
          </label>
          <InlineFeedback :message="message" />
          <button class="admin-auth__action" :disabled="submitting">비밀번호 변경</button>
        </form>
      </template>

      <!-- 변경 완료를 확인한 뒤 로그인으로 돌아가 새 비밀번호를 사용할 수 있습니다. -->
      <template v-else-if="screen === 'changed'">
        <div class="admin-auth__result">
          <span class="admin-auth__check" aria-hidden="true">✓</span>
        </div>
        <button class="admin-auth__action" type="button" @click="show('login')">
          로그인 화면으로
        </button>
      </template>

      <!-- 로그인 화면으로 돌아오는 로그아웃 요청도 이 공통 GIF에 연결합니다. -->
      <ApiQueryStatus :pending="submitting" label="계정 요청 처리 중" />
    </section>
  </main>
</template>
