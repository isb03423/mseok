<!-- 관리자/지역거점 소독시설관리자 로그인 화면 -->

<script setup>
import { Eye, EyeOff } from 'lucide-vue-next'
import { computed, nextTick, reactive, ref } from 'vue'
import AuthBrand from '../components/AuthBrand.vue'
import { ADMIN_DEMO_LOGINS, createAdminDemoAuth } from '../api/adminDemoAuth.js'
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

const auth = createAdminDemoAuth()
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
  const id = recoveredAccount.value.id
  return id.slice(0, Math.min(5, id.length - 1)) + '***'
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

// 입력한 아이디로 더미 계정을 찾고 비밀번호를 비교합니다. 성공한 경우에만 저장 설정과 화면을 갱신합니다.
function signIn() {
  const match = auth.signIn(login.id, login.password)
  if (!match) {
    invalidLogin.value = true
    message.value = ''
    return
  }
  if (login.remember) localStorage.setItem(SAVED_ID_KEY, login.id)
  else localStorage.removeItem(SAVED_ID_KEY)
  account.value = match
  show('dashboard')
}

// 로그인 상태를 비웁니다. 로그인 화면에 돌아오면 저장해 둔 아이디만 다시 채웁니다.
function signOut() {
  account.value = null
  login.id = localStorage.getItem(SAVED_ID_KEY) ?? ''
  show('login')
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
  identity.code = ''
  message.value = ''
}

// 유효한 번호를 기록하고 화면에서 고정된 시연용 인증 번호를 안내합니다. 실제 SMS는 보내지 않습니다.
function requestCode() {
  if (!validatePhone()) return
  requestedPhone.value = phone.value
  identity.code = ''
  message.value = '테스트 인증 번호는 123456입니다.'
}

// 요청한 번호와 인증 코드가 맞는지 먼저 확인한 뒤, 가입 정보와 일치하는 계정을 찾습니다.
function verifyIdentity() {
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
  show(screen.value === 'find' ? 'found' : 'change')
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
    signupIdMessage.value = '사용할 수 있는 아이디입니다.'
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
  message.value = '테스트 계정을 만들었습니다. 등록한 비밀번호로 로그인해 주세요.'
}

// 재설정에서는 두 입력값이 일치할 때만 새 비밀번호를 저장합니다.
async function changePassword() {
  if (password.value !== confirmation.value) {
    message.value = '새 비밀번호와 확인 값이 일치하지 않습니다.'
    return
  }
  // 시연 계정을 갱신해 다음 로그인부터 변경된 비밀번호를 사용합니다.
  auth.changePassword(recoveredAccount.value.id, password.value)
  login.id = recoveredAccount.value.id
  await show('changed')
}
</script>

<template>
  <!-- 로그인 성공 시 계정을 콘솔에 전달합니다. 콘솔이 logout 이벤트를 보내면 로그인으로 돌아갑니다. -->
  <AdminConsole v-if="screen === 'dashboard'" :account="account" @logout="signOut" />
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
              :aria-invalid="invalidLogin || undefined"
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
                :aria-invalid="invalidLogin || undefined"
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
          <p v-if="invalidLogin" class="admin-auth__error" role="alert">
            아이디 또는 비밀번호가 올바르지 않습니다.
          </p>
          <label class="admin-auth__choice admin-auth__remember">
            <input v-model="login.remember" type="checkbox" />아이디 저장
          </label>
          <button class="admin-auth__action">로그인</button>
        </form>
        <nav class="admin-auth__links" aria-label="관리자 계정 메뉴">
          <button type="button" @click="show('find')">아이디 찾기</button>
          <button type="button" @click="show('reset')">비밀번호 재설정</button>
          <button type="button" @click="show('signup')">회원가입</button>
        </nav>
        <p class="admin-auth__note">관리자 계정 발급은 소속 기관에 문의해주세요</p>
        <!-- details는 브라우저가 접고 펼치는 동작을 제공해 기본 로그인 화면을 간결하게 유지합니다. -->
        <details class="admin-auth__demo">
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

      <!-- 회원가입과 계정 찾기는 공통 폼을 사용합니다. 비밀번호, 아이디, 인증 번호는 단계에 맞춰 표시합니다. -->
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
            <!-- 가입 아이디에는 입력란 옆에 중복확인 버튼을 두고 결과를 바로 안내합니다. -->
            <div v-if="screen === 'signup'" class="admin-auth__field">
              <label for="admin-signup-id">아이디</label>
              <div class="admin-auth__id-check">
                <input
                  id="admin-signup-id"
                  v-model.trim="identity.id"
                  autocomplete="username"
                  placeholder="아이디 입력"
                  aria-describedby="admin-signup-id-result"
                  required
                  @input="clearSignupIdCheck"
                />
                <button class="admin-auth__request" type="button" @click="checkSignupId">
                  중복확인
                </button>
              </div>
              <span id="admin-signup-id-result" class="admin-auth__id-result" aria-live="polite">
                {{ signupIdMessage }}
              </span>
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
          <button class="admin-auth__action">
            {{ isRecovery ? '본인인증 및 확인' : '회원가입' }}
          </button>
        </form>
        <button class="admin-auth__back" type="button" @click="show('login')">
          로그인 화면으로
        </button>
      </template>

      <!-- 아이디 복구를 마치면 마스킹한 아이디와 이어서 수행할 작업을 표시합니다. -->
      <template v-else-if="screen === 'found'">
        <div class="admin-auth__result">
          <span class="admin-auth__check" aria-hidden="true">✓</span>
          <p>아이디 찾기 결과</p>
          <p class="admin-auth__subtitle">등록된 아이디입니다.</p>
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
          <button class="admin-auth__action">비밀번호 변경</button>
        </form>
      </template>

      <!-- 변경 완료를 확인한 뒤 로그인으로 돌아가 새 비밀번호를 사용할 수 있습니다. -->
      <template v-else-if="screen === 'changed'">
        <div class="admin-auth__result">
          <span class="admin-auth__check" aria-hidden="true">✓</span>
          <p>비밀번호 재설정 완료</p>
        </div>
        <button class="admin-auth__action" type="button" @click="show('login')">
          로그인 화면으로
        </button>
      </template>

      <p v-if="message" class="admin-auth__message" role="status">{{ message }}</p>
    </section>
  </main>
</template>
