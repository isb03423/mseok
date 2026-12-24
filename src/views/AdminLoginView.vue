<!-- 관리자/지역거점 소독시설관리자 로그인 화면 -->

<script setup>
import { Eye, EyeOff } from 'lucide-vue-next'
import { nextTick, onMounted, reactive, ref } from 'vue'
import AuthBrand from '../components/AuthBrand.vue'
import IdentityPanel from '../components/IdentityPanel.vue'
import SessionLoading from '../components/SessionLoading.vue'
import ApiQueryStatus from '../components/ApiQueryStatus.vue';
import InlineFeedback from '../components/InlineFeedback.vue';
import { showToast } from '../utils/feedback.js';
import { createAdminDemoAuth } from '../api/adminDemoAuth.js'
import { CONSOLE_MENU_KEY } from '../api/consoleMenus.js'
import {
  accountApiMessage, changeAdminPassword, changeAdminUserRole, confirmReset, createAdminUser, listAdminHubs,
  createLivestockManager, listLivestockFacilities, listLivestockManagers, updateLivestockManager,
  listAdminUsers, loginAdmin, requestAdminPasswordIdentity, restoreAdminLogin, updateAdminProfile, verifyAdminPasswordIdentity,
} from '../api/auth.js'
import { consumePortOneRedirect, portOneConfigured, startPortOne } from '../api/portone.js'
import { apiMessage, hasStoredSession, isDemoMode, logout } from '../api/client.js'
import AdminConsole from '../layouts/AdminConsole.vue'
import AdminAccountSetupDialog from '../components/AdminAccountSetupDialog.vue'

const SAVED_ID_KEY = 'admin-login.saved-id'
const PROFILE_SETUP_KEY = 'admin-login.profile-setup-pending'
// screen에 저장된 화면 이름을 한글 제목과 연결합니다.
const TITLES = {
  login: '로그인',
  reset: '비밀번호 찾기',
  identity: '본인 인증',
  change: '비밀번호 찾기',
  changed: '비밀번호 찾기',
  dashboard: '관리자 대시보드',
}

const demoMode = isDemoMode()
const auth = demoMode ? createAdminDemoAuth() : null
const submitting = ref(false)
const restoring = ref(!demoMode && hasStoredSession('admin'))
// 아이디 저장을 선택한 경우 아이디만 복원합니다. 비밀번호는 브라우저에 저장하지 않습니다.
const savedId = localStorage.getItem(SAVED_ID_KEY) ?? ''
// reactive는 여러 입력값을 객체 하나로 묶고, v-model은 입력값과 객체 속성을 연결합니다.
const login = reactive({ id: savedId, password: '', remember: Boolean(savedId) })
const recoveryId = ref('')
const password = ref('')
const confirmation = ref('')
// screen은 같은 URL에서 현재 표시할 단계입니다. heading은 실제 제목 요소를 가리킵니다.
const screen = ref('login')
const heading = ref(null)
// 로그인 오류와 그 밖의 안내를 나눠, 자격 증명이 맞지 않을 때만 빨간 오류를 표시합니다.
const invalidLogin = ref(false)
// 입력값은 유지하고, 입력란의 type만 바꿔 표시 여부를 전환합니다.
const isLoginPasswordVisible = ref(false)
const message = ref('')
// 로그인 계정과 시연 인증으로 확인한 복구 계정을 각각 기록합니다.
const account = ref(null)
const recoveredAccount = ref(null)
const resetToken = ref('')
const identityRetryMessage = '본인인증이 완료되지 않았습니다. 다시 시도해 주세요.'
// 새 로그인일 때만 종합현황 위에 계정 정보 입력 모달을 표시합니다.
const profileSetupOpen = ref(false)
const profileSaveError = ref('')
const profileBusy = ref(false)
const userManagement = demoMode ? {
  list: () => auth.listUsers(account.value.id),
  create: (draft) => auth.createUser(account.value.id, draft),
  changeRole: (id, role, organization) => auth.changeUserRole(account.value.id, id, role, organization),
  livestock: {
    list: () => auth.listLivestockManagers(account.value.id),
    facilities: () => auth.livestockFacilities(account.value.id),
    create: (draft) => auth.createLivestockManager(account.value.id, draft),
    update: (userId, changes) => auth.updateLivestockManager(account.value.id, userId, changes),
  },
} : {
  list: listAdminUsers,
  hubs: listAdminHubs,
  create: createAdminUser,
  changeRole: changeAdminUserRole,
  livestock: {
    list: listLivestockManagers,
    facilities: listLivestockFacilities,
    create: createLivestockManager,
    update: updateLivestockManager,
  },
}

// 탭에 세션 기록이 있을 때만 복원합니다. 확인이 끝나면 대시보드 또는 로그인 화면 중 하나를 표시합니다.
onMounted(async () => {
  if (demoMode) return
  const returned = consumePortOneRedirect('admin')
  if (returned !== undefined) {
    restoring.value = false
    if (!returned || typeof returned.action !== 'string' || !returned.action) {
      await show('reset')
      showToast(identityRetryMessage, 'warning')
      return
    }
    recoveryId.value = returned.action
    await show('identity')
    if (!returned.completed) {
      showToast(identityRetryMessage, 'warning')
      return
    }
    submitting.value = true
    try {
      await finishRecoveryIdentity(returned.id)
    } catch (error) {
      showToast(accountApiMessage(error, '본인인증에 실패했습니다.'), 'error')
    } finally {
      submitting.value = false
    }
    return
  }
  if (!restoring.value) return
  try {
    const restored = await restoreAdminLogin()
    if (restored) {
      account.value = restored
      // 새로고침으로 필수 입력을 건너뛰지 않도록 같은 탭의 미완료 표시를 복원합니다.
      profileSetupOpen.value = sessionStorage.getItem(PROFILE_SETUP_KEY) === 'true'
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
  password.value = ''
  confirmation.value = ''
  if (next === 'login') recoveryId.value = ''
  if (next === 'login' || next === 'reset' || next === 'identity') {
    recoveredAccount.value = null
    resetToken.value = ''
  }
  await nextTick()
  heading.value?.focus()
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
  profileSaveError.value = ''
  // 두 모드 모두 이름이나 휴대전화 번호가 비어 있는 계정에서만 초기 정보 입력 팝업을 엽니다.
  profileSetupOpen.value = !match.name || !/^010[0-9]{8}$/.test(match.phone?.replace(/\D/g, '') || '')
  if (!demoMode && profileSetupOpen.value) sessionStorage.setItem(PROFILE_SETUP_KEY, 'true')
  else sessionStorage.removeItem(PROFILE_SETUP_KEY)
  show('dashboard')
}

async function saveProfile(draft) {
  if (profileBusy.value) return
  profileBusy.value = true
  profileSaveError.value = ''
  const activeAccount = account.value
  try {
    // 시연과 실제 계정 모두 새 비밀번호를 입력한 경우 현재 비밀번호를 확인합니다.
    if (demoMode && draft.password && !auth.signIn(activeAccount.id, draft.currentPassword)) {
      profileSaveError.value = '현재 비밀번호가 올바르지 않습니다.'
      return
    }
    const saved = demoMode ? auth.updateProfile(activeAccount.id, draft) : await updateAdminProfile(draft)
    if (account.value !== activeAccount) return
    if (!demoMode && draft.password) {
      await changeAdminPassword(draft)
      if (account.value !== activeAccount) return
      showToast('비밀번호가 변경되었습니다. 새 비밀번호로 다시 로그인해 주세요.')
      await signOut()
      return
    }
    account.value = saved
    profileSetupOpen.value = false
    sessionStorage.removeItem(PROFILE_SETUP_KEY)
    showToast('계정 정보가 저장되었습니다.')
  } catch (error) {
    profileSaveError.value = accountApiMessage(error, '계정 정보를 저장하지 못했습니다.')
  } finally {
    profileBusy.value = false
  }
}

async function changeProfilePassword({ currentPassword, password }) {
  if (profileBusy.value) return
  profileBusy.value = true
  profileSaveError.value = ''
  try {
    if (demoMode) {
      if (!auth.signIn(account.value.id, currentPassword)) {
        profileSaveError.value = '현재 비밀번호가 올바르지 않습니다.'
        return
      }
      auth.changePassword(account.value.id, password)
      account.value = auth.findAccount(account.value.id)
      showToast('비밀번호가 변경되었습니다.')
    } else {
      const activeAccount = account.value
      await changeAdminPassword({ currentPassword, password })
      if (account.value !== activeAccount) return
      showToast('비밀번호가 변경되었습니다. 새 비밀번호로 다시 로그인해 주세요.')
      await signOut()
    }
  } catch (error) {
    profileSaveError.value = accountApiMessage(error, '비밀번호를 변경하지 못했습니다.')
  } finally {
    profileBusy.value = false
  }
}

// 로그인 상태를 비웁니다. 로그인 화면에 돌아오면 저장해 둔 아이디만 다시 채웁니다.
async function signOut() {
  if (submitting.value) return
  submitting.value = true
  account.value = null
  profileSetupOpen.value = false
  profileSaveError.value = ''
  sessionStorage.removeItem(PROFILE_SETUP_KEY)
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

// 입력한 아이디를 유지한 채 본인인증 단계로 이동합니다.
function openIdentity() {
  if (!recoveryId.value) return
  show('identity')
}

async function completeIdentity() {
  if (submitting.value) return
  if (demoMode) {
    const match = auth.findAccount(recoveryId.value)
    if (!match) {
      await show('reset')
      message.value = '입력한 정보와 일치하는 계정이 없습니다.'
      return
    }
    recoveredAccount.value = match
    await show('change')
    return
  }
  if (!portOneConfigured) {
    showToast('본인인증 서비스를 이용할 수 없습니다. 관리자에게 문의해 주세요.', 'error')
    return
  }
  if (!window.crypto?.randomUUID) {
    showToast('본인인증은 보안 연결이 필요합니다. HTTPS 주소에서 다시 시도해 주세요.', 'warning')
    return
  }
  submitting.value = true
  try {
    const request = await requestAdminPasswordIdentity(recoveryId.value)
    let completed
    try {
      completed = await startPortOne(request, recoveryId.value, 'admin')
    } catch {
      showToast('본인인증 창을 열지 못했습니다. 연결 상태와 팝업 설정을 확인해 주세요.', 'error')
      return
    }
    if (completed === undefined) return
    if (!completed) {
      showToast(identityRetryMessage, 'warning')
      return
    }
    await finishRecoveryIdentity(request.authRequestId)
  } catch (error) {
    showToast(accountApiMessage(error, '본인인증에 실패했습니다.'), 'error')
  } finally {
    submitting.value = false
  }
}

async function finishRecoveryIdentity(authRequestId) {
  const result = await verifyAdminPasswordIdentity(authRequestId)
  resetToken.value = result.resetToken
  await show('change')
}

// 재설정에서는 두 입력값이 일치할 때만 새 비밀번호를 저장합니다.
async function changePassword() {
  if (submitting.value) return
  if (password.value !== confirmation.value) {
    message.value = '새 비밀번호와 확인 값이 일치하지 않습니다.'
    return
  }
  if (!demoMode && !resetToken.value) return
  if (demoMode && !recoveredAccount.value) return
  submitting.value = true
  message.value = ''
  try {
    if (demoMode) auth.changePassword(recoveredAccount.value.id, password.value)
    else await confirmReset({ resetToken: resetToken.value, newPassword: password.value, newPasswordConfirm: confirmation.value })
    login.id = recoveryId.value
    resetToken.value = ''
    await show('changed')
    showToast('비밀번호가 변경되었습니다.')
  } catch (error) {
    message.value = accountApiMessage(error, '비밀번호를 변경하지 못했습니다.')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <!-- 로그인 성공 시 계정을 콘솔에 전달합니다. 콘솔이 logout 이벤트를 보내면 로그인으로 돌아갑니다. -->
  <template v-if="screen === 'dashboard'">
    <AdminConsole
      :account="account"
      :profile-save-error="profileSaveError"
      :profile-busy="profileBusy"
      :user-management="userManagement"
      @logout="signOut"
      @save-profile="saveProfile"
      @change-profile-password="changeProfilePassword"
      @clear-profile-error="profileSaveError = ''"
    />
    <AdminAccountSetupDialog
      v-if="profileSetupOpen"
      :save-error="profileSaveError"
      :busy="profileBusy"
      :account="account"
      @save="saveProfile"
    />
  </template>
  <SessionLoading v-else-if="restoring" />
  <main v-else class="admin-auth">
    <section
      class="admin-auth__panel"
      :class="['admin-auth__panel--' + screen, { 'driver-panel driver-panel--identity': screen === 'identity' }]"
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
          <button type="button" :disabled="submitting" @click="show('reset')">비밀번호 찾기</button>
        </nav>
      </template>

      <!-- 아이디를 입력한 뒤 계정에 등록된 정보로 본인인증을 진행합니다. -->
      <template v-else-if="screen === 'reset'">
        <p class="admin-auth__subtitle">계정 발급 시 등록한 정보로 본인인증을 진행합니다.</p>
        <form class="admin-auth__identity" @submit.prevent="openIdentity">
          <label class="admin-auth__field">
            아이디
            <input
              v-model.trim="recoveryId"
              autocomplete="username"
              placeholder="등록된 아이디"
              required
            />
          </label>
          <InlineFeedback :message="message" />
          <button class="admin-auth__action" :disabled="submitting">본인인증 및 확인</button>
        </form>
        <button class="admin-auth__back" type="button" :disabled="submitting" @click="show('login')">
          로그인 화면으로
        </button>
      </template>

      <IdentityPanel
        v-else-if="screen === 'identity'"
        :busy="submitting"
        @complete="completeIdentity"
        @close="show('reset')"
      />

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
        <button class="admin-auth__back" type="button" :disabled="submitting" @click="show('reset')">
          본인인증 다시 진행
        </button>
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
