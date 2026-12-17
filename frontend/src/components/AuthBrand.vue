<script setup>
import { inject } from 'vue'

// Vite가 PNG를 빌드 결과물에 포함하고, 배포 환경에서 사용할 주소를 이 변수에 넣습니다.
import logo from '../assets/images/bionex-logo.png'

// 두 로그인 화면의 버튼은 App에서 제공한 테마를 읽고 같은 전환 함수를 호출합니다.
const { isDark, toggleTheme } = inject('app-theme')
</script>

<template>
  <button class="app-theme__toggle" type="button" @click="toggleTheme">
    <span aria-hidden="true">{{ isDark ? '☀' : '☾' }}</span>
    {{ isDark ? '라이트 모드' : '다크 모드' }}
  </button>
  <!-- 원본 비율을 미리 알려 브라우저가 이미지가 내려오기 전에 로고 영역을 확보하게 합니다. -->
  <img
    class="auth-brand"
    :src="logo"
    alt="BIONEX Smart Farm Biosecurity"
    width="2170"
    height="725"
  />
</template>
