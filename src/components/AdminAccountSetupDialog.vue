<!-- 로그인 직후 표시되는 필수 계정 정보 입력 팝업 -->

<script setup>
import { reactive, ref } from 'vue'
import AppConfirmDialog from './AppConfirmDialog.vue'
import { updateAdminPhoneInput } from '../utils/adminPhone.js'

defineProps({
  saveError: { type: String, default: '' },
})
const emit = defineEmits(['save'])
const draft = reactive({ name: '', phone: '', password: '', confirmation: '' })
const formError = ref('')

// 마이페이지와 같은 관리자 전화번호 입력 형식을 사용합니다.
function updatePhone(event) {
  draft.phone = updateAdminPhoneInput(event)
}

// 전화번호와 비밀번호 확인을 검증한 뒤 부모에 저장할 값만 전달합니다.
function submit() {
  formError.value = ''
  const phone = draft.phone.replaceAll('-', '').replaceAll(' ', '')
  if (!draft.name || !/^010[0-9]{8}$/.test(phone) || !draft.password || !draft.confirmation) {
    formError.value = '이름, 휴대전화 번호, 비밀번호를 모두 올바르게 입력해 주세요.'
    return
  }
  if (draft.password !== draft.confirmation) {
    formError.value = '비밀번호와 비밀번호 재입력 값이 일치하지 않습니다.'
    return
  }
  emit('save', { name: draft.name, phone, password: draft.password })
}
</script>

<template>
  <AppConfirmDialog
    :model-value="true"
    title="계정 정보 입력"
    confirm-text="저장"
    :error="formError || saveError"
    :dismissible="false"
    @confirm="submit"
  >
    <form class="admin-account-setup flex flex-col gap-3" @submit.prevent="submit">
      <label class="admin-auth__field">
        이름
        <input v-model.trim="draft.name" autocomplete="name" placeholder="이름 입력" required />
      </label>
      <label class="admin-auth__field">
        전화번호
        <input
          :value="draft.phone"
          type="tel"
          inputmode="numeric"
          autocomplete="tel-national"
          placeholder="010-1234-5678"
          @input="updatePhone"
          required
        />
      </label>
      <label class="admin-auth__field">
        비밀번호
        <input
          v-model="draft.password"
          type="password"
          autocomplete="new-password"
          placeholder="비밀번호 입력"
          required
        />
      </label>
      <label class="admin-auth__field">
        비밀번호 재입력
        <input
          v-model="draft.confirmation"
          type="password"
          autocomplete="new-password"
          placeholder="비밀번호 재입력"
          required
        />
      </label>
    </form>
  </AppConfirmDialog>
</template>
