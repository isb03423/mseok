<script setup>
// 관리자와 운전자 화면에서 인증 안내와 버튼을 공유합니다.
defineProps({
  busy: Boolean,
  mock: Boolean,
})
defineEmits(['complete', 'close'])
</script>

<template>
  <div class="driver-intro">
    <span class="driver-phone" aria-hidden="true"></span>
    <h2>본인인증</h2>
    <p>{{ mock ? '테스트용 본인인증을 진행합니다.' : '휴대폰 본인인증을 진행해 주세요.' }}</p>
  </div>
  <div class="driver-intro__actions">
    <button class="admin-auth__action" :disabled="busy" @click="$emit('complete')">
      {{ mock ? '인증 완료' : '본인인증 시작' }}
    </button>
    <button class="admin-auth__action admin-auth__action--secondary" :disabled="busy" @click="$emit('close')">
      닫기
    </button>
  </div>
</template>
