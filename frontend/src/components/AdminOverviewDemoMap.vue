<script setup>
import { ref } from 'vue'

// 지도 좌표는 시연용 SVG에서만 쓰는 좌표입니다. 지도의 확대는 이 좌표 전체에 같은 비율로 적용합니다.
const points = [
  [91, 46, 0],
  [113, 56, 1],
  [132, 41, 0],
  [152, 56, 0],
  [100, 78, 0],
  [121, 89, 1],
  [147, 80, 1],
  [169, 79, 0],
  [85, 99, 1],
  [104, 119, 1],
  [133, 113, 0],
  [159, 110, 1],
  [186, 104, 0],
  [77, 125, 0],
  [93, 151, 0],
  [122, 147, 0],
  [154, 142, 1],
  [177, 154, 0],
  [102, 175, 0],
  [139, 174, 1],
  [161, 174, 0],
  [78, 191, 1],
  [113, 204, 0],
  [144, 196, 0],
]
const zoom = ref(1)
function changeZoom(amount) {
  zoom.value = Math.min(2, Math.max(1, Number((zoom.value + amount).toFixed(1))))
}
</script>

<template>
  <div class="overview-map__demo">
    <svg viewBox="50 22 168 217" role="img" aria-label="시연용 대한민국 방역시설 분포도">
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
          v-for="([x, y, kind], index) in points"
          :key="index"
          :transform="`translate(${x} ${y})`"
          :class="kind ? 'overview-map__pin--blue' : 'overview-map__pin--green'"
        >
          <path d="M0 5C-1 3-5 0-5-3a5 5 0 1 1 10 0c0 3-4 6-5 8z" />
          <circle cy="-3" r="1.8" fill="white" />
        </g>
      </g>
    </svg>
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
