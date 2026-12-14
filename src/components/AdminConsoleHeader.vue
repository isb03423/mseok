<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { Bell, ChevronDown, Menu, UserRound, X } from 'lucide-vue-next'

// 계정 정보와 팝업 상태를 부모에게서 받습니다. 클릭 결과는 이벤트로 전달합니다.
// 이렇게 하면 메뉴 이동이나 Escape 키로도 부모가 사이드바와 팝업을 함께 닫을 수 있습니다.
const props = defineProps({
  account: { type: Object, required: true },
  roleLabel: { type: String, required: true },
  sidebarOpen: { type: Boolean, required: true },
  popover: { type: String, required: true },
  alerts: { type: Array, default: () => [] },
})
const emit = defineEmits(['toggle-sidebar', 'toggle-popover', 'logout'])

// 읽지 않은 항목 수를 벨 배지에 표시합니다. 목록과 배지는 부모가 전달한 같은 데이터에서 계산합니다.
const unreadCount = computed(() => props.alerts.filter((alert) => alert.unread).length)

// Date는 현재 시각을 담고, Intl.DateTimeFormat은 한국 표준시로 표시할 문자열을 만듭니다.
const now = ref(new Date())
const clock = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
})
const timestamp = computed(() => clock.format(now.value).replaceAll('-', '.'))
let clockTimer

// 헤더가 나타나면 초마다 갱신하고, 로그아웃 등으로 사라질 때 타이머를 해제합니다.
onMounted(() => {
  clockTimer = window.setInterval(() => {
    now.value = new Date()
  }, 1000)
})
onUnmounted(() => window.clearInterval(clockTimer))
</script>

<template>
  <!-- aria-expanded로 모바일 메뉴와 헤더 팝업이 열려 있는지 보조기기에 알립니다. -->
  <header class="ops-header">
    <button
      class="ops-header__mobile"
      type="button"
      :aria-expanded="sidebarOpen"
      aria-controls="console-sidebar"
      :aria-label="sidebarOpen ? '메뉴 닫기' : '메뉴 열기'"
      @click="emit('toggle-sidebar')"
    >
      <component :is="sidebarOpen ? X : Menu" aria-hidden="true" />
    </button>
    <time class="ops-header__clock" :datetime="now.toISOString()">{{ timestamp }}</time>
    <button
      type="button"
      aria-label="알림"
      class="ops-header__bell"
      :aria-expanded="popover === 'alerts'"
      aria-controls="console-alerts"
      @click="emit('toggle-popover', 'alerts')"
    >
      <Bell aria-hidden="true" />
      <span
        v-if="unreadCount"
        class="ops-header__badge"
        :aria-label="'읽지 않은 알림 ' + unreadCount + '건'"
        >{{ unreadCount }}</span
      >
    </button>
    <button
      class="ops-header__profile"
      type="button"
      :aria-expanded="popover === 'profile'"
      aria-controls="console-profile"
      @click="emit('toggle-popover', 'profile')"
    >
      <UserRound aria-hidden="true" />
      <span>{{ roleLabel }}</span>
      <ChevronDown class="ops-header__chevron" aria-hidden="true" />
    </button>
    <div
      v-show="popover === 'alerts'"
      id="console-alerts"
      class="ops-header__popover"
      :class="{ 'ops-header__popover--alerts': alerts.length }"
    >
      <strong>{{ alerts.length ? '주요 알림' : '알림' }}</strong>
      <ul v-if="alerts.length" class="ops-alerts">
        <li v-for="alert in alerts" :key="alert.text">
          <span
            class="ops-alerts__indicator"
            :class="'ops-alerts__indicator--' + alert.severity"
            aria-hidden="true"
          ></span>
          <span>{{ alert.text }}</span>
          <time>{{ alert.time }}</time>
        </li>
      </ul>
      <p v-else>표시할 알림이 없습니다.</p>
    </div>
    <div v-show="popover === 'profile'" id="console-profile" class="ops-header__popover">
      <strong>{{ account.name }}</strong>
      <p>{{ account.organization }}</p>
      <button type="button" @click="emit('logout')">로그아웃</button>
    </div>
  </header>
</template>
