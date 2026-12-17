<script setup>
import { provide, ref } from 'vue'
import { ElConfigProvider } from 'element-plus'
import ko from 'element-plus/es/locale/lang/ko'

// 브라우저에 저장할 테마 설정의 키입니다. 선택 기록이 없으면 기기 설정을 확인합니다.
const THEME_KEY = 'admin-theme'
const savedTheme = localStorage.getItem(THEME_KEY)
// ref는 값이 바뀔 때 화면도 다시 그립니다. 스크립트에서는 .value로 값을 읽고 씁니다.
const isDark = ref(
  savedTheme === 'dark' ||
    (savedTheme !== 'light' &&
      window.matchMedia?.('(prefers-color-scheme: dark)')?.matches === true),
)

// 클릭하면 현재 모드를 뒤집고, 새로고침 후에도 같은 선택을 복원하도록 저장합니다.
function toggleTheme() {
  isDark.value = !isDark.value
  localStorage.setItem(THEME_KEY, isDark.value ? 'dark' : 'light')
}

// 콘솔 사이드바에서도 로그인 화면과 같은 테마 상태를 사용합니다.
provide('app-theme', { isDark, toggleTheme })
</script>

<template>
  <ElConfigProvider :locale="ko">
    <div class="app-theme" :data-theme="isDark ? 'dark' : 'light'">
      <!-- 현재 URL에 해당하는 관리자 또는 운전자 화면을 이 자리에 표시합니다. -->
      <RouterView />
    </div>
  </ElConfigProvider>
</template>
