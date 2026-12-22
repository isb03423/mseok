<script setup>
import { computed, ref } from 'vue'

const props = defineProps({ markers: { type: Array, default: () => [] } })
const emit = defineEmits(['retry'])
// 지도 SDK 없이도 전달받은 시설 좌표의 대략적인 분포를 보여 줍니다.
// 개략도는 정밀한 지도 좌표나 시설 접근 경로를 확인하는 용도로 사용하지 않습니다.
const points = computed(() => props.markers.filter(({ latitude, longitude }) =>
  latitude >= 33 && latitude <= 39 && longitude >= 124 && longitude <= 132).map((marker) => ({
  ...marker,
  x: 72 + (marker.longitude - 124) * 17,
  y: 28 + (39 - marker.latitude) * 32,
})))
const zoom = ref(1)
function changeZoom(amount) {
  zoom.value = Math.min(2, Math.max(1, Number((zoom.value + amount).toFixed(1))))
}
</script>

<template>
  <div class="overview-map__demo">
    <svg viewBox="50 22 168 217" role="img" aria-label="대한민국 방역시설 분포 개략도">
      <g :transform="`translate(133 120) scale(${zoom}) translate(-133 -120)`">
        <path
          class="overview-map__land"
          d="M150 24l10 9 11 17 13 14 8 19 8 17-2 14 5 17-3 17-9 12-10 6 1 12-10 8-14-1-8 10-14-2-8 9-10-1-5 14-13-4-7 4-5-8-13 6-8-9 5-10-9-8-5-14 4-10-6-10 8-10-3-10 11-12-4-9 7-8-5-9 10-4 3-10 16-3 5-8 17 2 7-7 13 2z M144 222l8-6 16 1 5 7-10 6-15-2z"
        />
        <path
          class="overview-map__boundary"
          d="M88 68l25 19 18-19 30-3m-47 22-4 27 18 12 24-10 34-7m-76 5-29 12m47 0 2 28-22 16-30-8m52-8 26-13 40 8m-66 5 14 27 30 3m-66-14 2 23-17 13"
        />
        <g
          v-for="point in points"
          :key="point.id"
          :transform="`translate(${point.x} ${point.y})`"
          :class="point.tone === 'checkpoint' ? 'overview-map__pin--blue' : 'overview-map__pin--green'"
        >
          <title>{{ point.title }}</title>
          <path d="M0 5C-1 3-5 0-5-3a5 5 0 1 1 10 0c0 3-4 6-5 8z" />
          <circle cy="-3" r="1.8" fill="white" />
        </g>
      </g>
    </svg>
    <button type="button" class="kakao-map__notice overview-map__fallback-note" @click="emit('retry')">
      개략도 · 지도 다시 연결
    </button>
    <div class="kakao-map__zoom overview-map__zoom">
      <button
        type="button"
        aria-label="지도 확대"
        :disabled="zoom >= 2"
        @click="changeZoom(0.2)"
      >
        +
      </button>
      <button
        type="button"
        aria-label="지도 축소"
        :disabled="zoom <= 1"
        @click="changeZoom(-0.2)"
      >
        −
      </button>
    </div>
  </div>
</template>
