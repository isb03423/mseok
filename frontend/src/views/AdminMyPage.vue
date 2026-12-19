<!-- 	관리자·거점소독시설 관리자 마이페이지. 내 정보 조회·수정 및 비밀번호 변경 -->

<script setup>
import { computed, nextTick, reactive, ref, watch } from 'vue'
import InlineFeedback from '../components/InlineFeedback.vue'
import ApiQueryStatus from '../components/ApiQueryStatus.vue'
import { formatAdminPhone, updateAdminPhoneInput } from '../utils/adminPhone.js'

const props = defineProps({
  account: { type: Object, required: true },
  roleLabel: { type: String, required: true },
  saveError: { type: String, default: '' },
  busy: Boolean,
})
const emit = defineEmits(['save', 'change-password', 'clear-error'])
const editing = ref('')
const formError = ref('')
const currentPasswordInput = ref(null)
const draft = reactive({ name: '', phone: '', currentPassword: '', password: '', confirmation: '' })
const phoneDisplay = computed(() => {
  const phone = props.account.phone
  return phone && /^[0-9 -]+$/.test(phone) ? formatAdminPhone(phone) : phone || '—'
})

// 정보 수정에서는 이름과 전화번호만 편집합니다.
function startEditing() {
  Object.assign(draft, {
    name: props.account.name || '',
    phone: phoneDisplay.value === '—' ? '' : phoneDisplay.value,
    currentPassword: '',
    password: '',
    confirmation: '',
  })
  formError.value = ''
  emit('clear-error')
  editing.value = 'profile'
}

// 비밀번호 변경은 별도 입력 단계로 열고 현재 비밀번호도 확인합니다.
async function startPasswordChange() {
  Object.assign(draft, { currentPassword: '', password: '', confirmation: '' })
  formError.value = ''
  emit('clear-error')
  editing.value = 'password'
  await nextTick()
  currentPasswordInput.value?.focus()
}

function cancelEditing() {
  Object.assign(draft, { name: '', phone: '', currentPassword: '', password: '', confirmation: '' })
  formError.value = ''
  emit('clear-error')
  editing.value = ''
}

function updatePhone(event) {
  draft.phone = updateAdminPhoneInput(event)
}

// 계정 정보와 비밀번호 변경은 카드별 폼에서 독립적으로 제출합니다.
function submitProfile() {
  if (props.busy || editing.value !== 'profile') return
  formError.value = ''
  const phone = draft.phone.replaceAll('-', '')
  if (!draft.name || !/^010[0-9]{8}$/.test(phone)) {
    formError.value = '이름과 휴대전화 번호를 올바르게 입력해 주세요.'
    return
  }
  emit('save', { name: draft.name, phone })
}

function submitPassword() {
  if (props.busy) return
  formError.value = ''
  if (!draft.currentPassword || !draft.password || !draft.confirmation) {
    formError.value = '현재 비밀번호와 새 비밀번호를 모두 입력해 주세요.'
    return
  }
  if (draft.password !== draft.confirmation) {
    formError.value = '비밀번호와 비밀번호 재입력 값이 일치하지 않습니다.'
    return
  }
  emit('change-password', { currentPassword: draft.currentPassword, password: draft.password })
}

// 부모가 저장한 최신 계정 정보를 전달하면 읽기 화면으로 돌아갑니다.
watch(() => props.account, cancelEditing)
</script>

<template>
  <div class="admin-profile-layout" :class="{ 'admin-profile-layout--password': editing === 'password' }">
    <section class="admin-auth__panel admin-profile" aria-label="내 계정 정보">
      <form class="flex flex-col gap-4" @submit.prevent="submitProfile">
        <div class="admin-auth__field">
          <span>아이디</span>
          <p class="admin-profile__value">{{ account.id || '—' }}</p>
        </div>
        <label v-if="editing === 'profile'" class="admin-auth__field">
          이름
          <input v-model.trim="draft.name" autocomplete="name" required />
        </label>
        <div v-else class="admin-auth__field">
          <span>이름</span>
          <p class="admin-profile__value">{{ account.name || '—' }}</p>
        </div>
        <label v-if="editing === 'profile'" class="admin-auth__field">
          전화번호
          <input
            :value="draft.phone"
            type="tel"
            inputmode="numeric"
            autocomplete="tel-national"
            placeholder="010-1234-5678"
            required
            @input="updatePhone"
          />
        </label>
        <div v-else class="admin-auth__field">
          <span>전화번호</span>
          <p class="admin-profile__value">{{ phoneDisplay }}</p>
        </div>
        <div class="admin-auth__field">
          <span>사용자 유형</span>
          <p class="admin-profile__value">{{ roleLabel }}</p>
        </div>
        <div class="admin-auth__field">
          <span>소속 기관 / 시설</span>
          <p class="admin-profile__value">{{ account.organization || '—' }}</p>
        </div>
        <template v-if="editing === 'profile'">
          <InlineFeedback :message="formError || saveError" />
          <div class="flex gap-3">
            <button class="admin-auth__action admin-auth__action--secondary" type="button" :disabled="busy" @click="cancelEditing">
              취소
            </button>
            <button class="admin-auth__action" type="submit" :disabled="busy">저장</button>
          </div>
        </template>
        <div v-else class="flex gap-3">
          <button class="admin-auth__action" type="button" :disabled="busy" @click="startEditing">정보 수정</button>
          <button
            class="admin-auth__action admin-auth__action--secondary"
            type="button"
            :disabled="busy"
            :aria-expanded="editing === 'password'"
            @click="editing === 'password' ? cancelEditing() : startPasswordChange()"
          >
            비밀번호 변경
          </button>
        </div>
      </form>
    </section>

    <!-- 계정 정보 카드는 그대로 보이고, 비밀번호 변경 폼만 옆에 별도로 표시합니다. -->
    <section
      v-if="editing === 'password'"
      class="admin-auth__panel admin-profile admin-profile--password"
      aria-labelledby="admin-profile-password-heading"
    >
      <h2 id="admin-profile-password-heading" class="m-0 mb-4">비밀번호 변경</h2>
      <form class="flex flex-col gap-4" @submit.prevent="submitPassword">
        <label class="admin-auth__field">
          현재 비밀번호
          <input
            ref="currentPasswordInput"
            v-model="draft.currentPassword"
            type="password"
            autocomplete="current-password"
            placeholder="현재 비밀번호 입력"
            required
          />
        </label>
        <label class="admin-auth__field">
          새 비밀번호
          <input
            v-model="draft.password"
            type="password"
            autocomplete="new-password"
            placeholder="새 비밀번호 입력"
            required
          />
        </label>
        <label class="admin-auth__field">
          비밀번호 재입력
          <input
            v-model="draft.confirmation"
            type="password"
            autocomplete="new-password"
            placeholder="새 비밀번호 재입력"
            required
          />
        </label>
        <InlineFeedback :message="formError || saveError" />
        <div class="flex gap-3">
          <button class="admin-auth__action admin-auth__action--secondary" type="button" :disabled="busy" @click="cancelEditing">
            취소
          </button>
          <button class="admin-auth__action" type="submit" :disabled="busy">변경</button>
        </div>
      </form>
    </section>
    <ApiQueryStatus :pending="busy" label="계정 정보 처리 중" />
  </div>
</template>
