<script setup>
import { inject, ref } from 'vue'
import {
  Building2,
  ChartNoAxesColumn,
  ChevronDown,
  FileText,
  LayoutGrid,
  LogOut,
  MapPin,
  Moon,
  ScanLine,
  ShieldCheck,
  Sun,
  Truck,
} from 'lucide-vue-next'
import logo from '../assets/images/bionex-logo.png'

// 부모 레이아웃에서 메뉴 목록과 현재 선택을 받습니다.
// 메뉴 클릭은 select-page 이벤트로 전달하고, 실제 화면 이동과 포커스는 부모가 처리합니다.
defineProps({
  groups: { type: Array, required: true },
  overview: { type: Object, required: true },
  selected: { type: Object, required: true },
  sidebarOpen: { type: Boolean, required: true },
})
const emit = defineEmits(['select-page', 'logout'])

// App.vue에서 제공하는 테마 설정을 공유하므로 로그인 화면에도 같은 모드가 적용됩니다.
const { isDark, toggleTheme } = inject('app-theme')
const icons = {
  truck: Truck,
  pin: MapPin,
  building: Building2,
  shield: ShieldCheck,
  chart: ChartNoAxesColumn,
  scan: ScanLine,
  document: FileText,
}

// 그룹 접기 상태는 사이드바에서만 사용합니다. 접힌 그룹 이름을 목록에 보관합니다.
const collapsed = ref([])
function toggleGroup(label) {
  collapsed.value = collapsed.value.includes(label)
    ? collapsed.value.filter((item) => item !== label)
    : [...collapsed.value, label]
}
</script>

<template>
  <!-- 데스크톱에서는 항상 표시하고, 모바일에서는 부모가 전달한 열림 상태에 따라 표시합니다. -->
  <aside id="console-sidebar" class="ops-sidebar" :class="{ 'ops-sidebar--open': sidebarOpen }">
    <button
      class="ops-sidebar__brand"
      type="button"
      aria-label="BIONEX 종합현황"
      @click="emit('select-page', overview)"
    >
      <img :src="logo" alt="BIONEX Smart Farm Biosecurity" width="2170" height="725" />
    </button>
    <!-- 하위 메뉴가 있는 항목은 접기 버튼을, 단일 메뉴는 바로 이동하는 버튼을 표시합니다. -->
    <nav class="ops-sidebar__nav" aria-label="업무 메뉴">
      <button
        class="ops-sidebar__row"
        type="button"
        :aria-current="selected === overview ? 'page' : undefined"
        @click="emit('select-page', overview)"
      >
        <LayoutGrid aria-hidden="true" />
        <span>종합현황</span>
      </button>
      <div v-for="(group, index) in groups" :key="group.label" class="ops-sidebar__group">
        <button
          v-if="group.children"
          class="ops-sidebar__row"
          type="button"
          :aria-expanded="!collapsed.includes(group.label)"
          :aria-controls="'console-group-' + index"
          @click="toggleGroup(group.label)"
        >
          <component :is="icons[group.icon]" aria-hidden="true" />
          <span>{{ group.label }}</span>
          <ChevronDown class="ops-sidebar__chevron" aria-hidden="true" />
        </button>
        <div
          v-if="group.children"
          v-show="!collapsed.includes(group.label)"
          :id="'console-group-' + index"
        >
          <button
            v-for="page in group.children"
            :key="page.label"
            class="ops-sidebar__subrow"
            type="button"
            :aria-current="selected === page ? 'page' : undefined"
            @click="emit('select-page', page)"
          >
            {{ page.label }}
          </button>
        </div>
        <button
          v-else
          class="ops-sidebar__row"
          type="button"
          :aria-current="selected === group ? 'page' : undefined"
          @click="emit('select-page', group)"
        >
          <component :is="icons[group.icon]" aria-hidden="true" />
          <span>{{ group.label }}</span>
        </button>
      </div>
    </nav>
    <!-- 테마 전환은 앱 공통 상태를 바꾸고, 로그아웃은 부모 화면에서 처리하도록 알립니다. -->
    <div class="ops-sidebar__footer">
      <button
        class="ops-sidebar__row"
        type="button"
        :aria-label="isDark ? '라이트 모드로 전환' : '다크 모드로 전환'"
        @click="toggleTheme"
      >
        <component :is="isDark ? Sun : Moon" aria-hidden="true" /><span>화면모드 전환</span>
      </button>
      <button class="ops-sidebar__row" type="button" @click="emit('logout')">
        <LogOut aria-hidden="true" /><span>로그아웃</span>
      </button>
    </div>
  </aside>
</template>
