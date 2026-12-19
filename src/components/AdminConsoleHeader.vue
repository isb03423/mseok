<script setup>
import { computed, onMounted, onUnmounted, ref, useTemplateRef, watch } from 'vue'
import ApiQueryStatus from './ApiQueryStatus.vue'
import { Bell, ChevronDown, Menu, UserRound, X } from 'lucide-vue-next'

// 계정 정보와 팝업 상태를 부모에게서 받습니다. 클릭 결과는 이벤트로 전달합니다.
// 이렇게 하면 메뉴 이동이나 Escape 키로도 부모가 사이드바와 팝업을 함께 닫을 수 있습니다.
const props = defineProps({
  account: { type: Object, required: true },
  roleLabel: { type: String, required: true },
  sidebarOpen: { type: Boolean, required: true },
  popover: { type: String, required: true },
  serverUnreadCount: { type: Number, default: undefined },
  alertsPending: Boolean,
  alertsError: { type: String, default: '' },
  alertsConnectionMessage: { type: String, default: '' },
  markingAllRead: Boolean,
  alerts: { type: Array, default: () => [] },
})
const emit = defineEmits([
  'toggle-sidebar',
  'toggle-popover',
  'close-popover',
  'logout',
  'open-my-page',
  'retry-alerts',
  'select-alert',
  'read-all-alerts',
]);

const bellButton = useTemplateRef('bellButton');
const profileButton = useTemplateRef('profileButton');
const alertsPopover = useTemplateRef('alertsPopover');
const alertsList = useTemplateRef('alertsList');
const profilePopover = useTemplateRef('profilePopover');

// 주요 알림 창 위에서 마우스 휠을 굴리면 본문이 아닌 알림 목록만 스크롤되도록 제어합니다.
function handleAlertsWheel(event) {
  if (!event.deltaY) return;
  const list = alertsList.value;
  if (!list || list.scrollHeight <= list.clientHeight) {
    event.preventDefault();
    return;
  }
  const insideList = event.target instanceof Node && list.contains(event.target);
  if (!insideList) {
    event.preventDefault();
    list.scrollTop += event.deltaY;
    return;
  }
  const atTop = event.deltaY < 0 && list.scrollTop <= 0;
  const atBottom = event.deltaY > 0 && list.scrollTop + list.clientHeight >= list.scrollHeight - 1;
  if (atTop || atBottom) {
    event.preventDefault();
  }
}

// 열려 있는 팝업과 헤더 전환 버튼 바깥을 클릭하면 부모에 팝업 닫기를 요청합니다.
function handleOutsideInteract(event) {
  if (!props.popover || !(event.target instanceof Node)) return;
  const activePopover = props.popover === 'alerts' ? alertsPopover.value : profilePopover.value;
  if (
    activePopover?.contains(event.target) ||
    bellButton.value?.contains(event.target) ||
    profileButton.value?.contains(event.target)
  ) {
    return;
  }
  emit('close-popover');
}

// 팝업이 열려 있을 때만 문서 바깥 클릭을 감지하고, 닫히거나 헤더가 사라지면 리스너를 해제합니다.
watch(
  () => Boolean(props.popover),
  (open, _, onCleanup) => {
    if (!open || typeof document === 'undefined') return;
    document.addEventListener('pointerdown', handleOutsideInteract, true);
    document.addEventListener('click', handleOutsideInteract, true);
    onCleanup(() => {
      document.removeEventListener('pointerdown', handleOutsideInteract, true);
      document.removeEventListener('click', handleOutsideInteract, true);
    });
  },
  { immediate: true },
);

// 읽지 않은 항목 수를 벨 배지에 표시합니다. 100건 이상은 아이콘을 가리지 않게 99+로 줄입니다.
const unreadCount = computed(() => props.serverUnreadCount ?? props.alerts.filter((alert) => alert.unread).length);
const badgeText = computed(() => (unreadCount.value > 99 ? '99+' : String(unreadCount.value)));
// 헤더에는 사용자 이름을 "XXX님"으로 표시하고, 이름이 없으면 역할명으로 대체합니다.
const profileLabel = computed(() => {
  const name = props.account.name?.trim();
  return name ? `${name}님` : props.roleLabel;
});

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
      ref="bellButton"
      type="button"
      aria-label="알림"
      :title="alertsConnectionMessage || '알림'"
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
        >{{ badgeText }}</span
      >
    </button>
    <button
      ref="profileButton"
      class="ops-header__profile"
      type="button"
      :aria-expanded="popover === 'profile'"
      aria-controls="console-profile"
      @click="emit('toggle-popover', 'profile')"
    >
      <UserRound aria-hidden="true" />
      <span>{{ profileLabel }}</span>
      <ChevronDown class="ops-header__chevron" aria-hidden="true" />
    </button>
    <div
      v-show="popover === 'alerts'"
      id="console-alerts"
      ref="alertsPopover"
      class="ops-header__popover"
      :class="{ 'ops-header__popover--alerts': alerts.length }"
      @wheel="handleAlertsWheel"
    >
      <div class="ops-alerts__header">
        <strong>{{ alerts.length ? '주요 알림' : '알림' }}</strong>
        <button
          v-if="alerts.length"
          type="button"
          class="ops-alerts__read-all"
          :disabled="!unreadCount || markingAllRead"
          @click="emit('read-all-alerts')"
        >
          모두 읽음
        </button>
      </div>
      <p v-if="alertsConnectionMessage" class="ops-alerts__connection" role="status">
        {{ alertsConnectionMessage }}
      </p>
      <ApiQueryStatus
        :pending="popover === 'alerts' && alertsPending"
        :error="alertsError"
        @retry="emit('retry-alerts')"
      />
      <ul v-if="alerts.length" ref="alertsList" class="ops-alerts">
        <li v-for="alert in alerts" :key="alert.id ?? alert.text">
          <button
            type="button"
            class="ops-alerts__item"
            :class="{ 'ops-alerts__item--read': !alert.unread }"
            @click="emit('select-alert', alert)"
          >
            <span
              class="ops-alerts__indicator"
              :class="'ops-alerts__indicator--' + alert.severity"
              aria-hidden="true"
            ></span>
            <span class="ops-alerts__text">{{ alert.text }}</span>
            <span class="ops-alerts__meta">
              <span
                class="ops-alerts__state"
                :class="alert.unread ? 'ops-alerts__state--unread' : 'ops-alerts__state--read'"
                >{{ alert.unread ? '안 읽음' : '읽음' }}</span
              >
              <time :datetime="alert.createdAt" :title="alert.fullTime || alert.time">{{ alert.time }}</time>
            </span>
          </button>
        </li>
      </ul>
      <p v-else-if="!alertsPending && !alertsError">표시할 알림이 없습니다.</p>
    </div>
    <div
      v-show="popover === 'profile'"
      id="console-profile"
      ref="profilePopover"
      class="ops-header__popover"
    >
      <strong>{{ roleLabel }}</strong>
      <p>{{ account.organization }}</p>
      <!-- 계정 메뉴의 두 작업을 같은 줄에 놓고 마이페이지 이동은 부모에게 전달합니다. -->
      <div class="flex items-center justify-between gap-4">
        <button type="button" @click="emit('logout')">로그아웃</button>
        <button type="button" @click="emit('open-my-page')">마이페이지</button>
      </div>
    </div>
  </header>
</template>
