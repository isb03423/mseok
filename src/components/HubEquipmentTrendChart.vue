<script setup>
import { computed } from 'vue'
import { timePart } from '../api/operations.js'

// 아이콘은 일반 컴포넌트 또는 Lucide의 함수형 컴포넌트로 전달됩니다.
const props = defineProps({
  series: { type: Object, required: true },
  icon: { type: [Object, Function], required: true },
})

// 차트의 위아래 범위와 계측값을 SVG 좌표에 맞춰 변환합니다.
// 측정값이 기본 범위를 벗어나면 축을 넓혀 실제 변화가 잘리지 않게 합니다.
const bounds = { left: 56, right: 375, top: 15, bottom: 112 }
const limits = computed(() => {
  const step = (props.series.max - props.series.min) / props.series.divisions
  return {
    min: Math.min(props.series.min, Math.floor(Math.min(...props.series.values) / step) * step),
    max: Math.max(props.series.max, Math.ceil(Math.max(...props.series.values) / step) * step),
  }
})
const axis = computed(() => Array.from({ length: props.series.divisions + 1 }, (_, index) =>
  limits.value.max - (limits.value.max - limits.value.min) * index / props.series.divisions,
))
const xAt = (index, count) => bounds.left + (bounds.right - bounds.left) * index / Math.max(1, count - 1)
const yAt = (value) => bounds.bottom - (value - limits.value.min) / (limits.value.max - limits.value.min) * (bounds.bottom - bounds.top)
// 서버 계측 간격이 비어 있을 수 있어, 실제 측정 시각이 있으면 시간 차이에 맞춰 점을 배치합니다.
const timestamps = computed(() => props.series.timestamps?.map((value) => Date.parse(value)) ?? [])
const timeX = (time) => bounds.left + (bounds.right - bounds.left) *
  (time - timestamps.value[0]) / Math.max(1, timestamps.value.at(-1) - timestamps.value[0])
const points = computed(() => props.series.values.map((value, index, values) => ({
  x: timestamps.value.length ? timeX(timestamps.value[index]) : xAt(index, values.length), y: yAt(value),
})))
const line = computed(() => points.value.map(({ x, y }) => x + ',' + y).join(' '))
const lastPoint = computed(() => points.value.at(-1))
const lastValue = computed(() => props.series.values.at(-1))
const valueLabel = (value) => value.toFixed(props.series.decimals) + ' ' + props.series.unit
const timeLabels = computed(() => {
  if (!timestamps.value.length) return ['08:00', '09:00', '10:00', '11:00', '12:00', '13:00', '14:00']
    .map((label, index, values) => ({ label, x: xAt(index, values.length) }))
  const indices = [...new Set([0, Math.floor((timestamps.value.length - 1) / 2), timestamps.value.length - 1])]
  return indices.map((index) => ({ label: timePart(props.series.timestamps[index]), x: timeX(timestamps.value[index]) }))
})
</script>

<template>
  <section class="vehicle-register__card equipment-chart" :class="'equipment-chart--' + series.tone">
    <header class="gps-panel__header"><h2><component :is="icon" aria-hidden="true" />{{ series.title }}</h2></header>
    <!-- 선, 마지막 점, 값 표시는 같은 마지막 측정값을 사용합니다. -->
    <svg v-if="lastPoint" viewBox="0 0 390 137" role="img" :aria-label="series.title + ', 마지막 측정 ' + valueLabel(lastValue)">
      <g v-for="tick in axis" :key="tick">
        <line :x1="bounds.left" :x2="bounds.right" :y1="yAt(tick)" :y2="yAt(tick)" class="equipment-chart__grid" />
        <text x="50" :y="yAt(tick) + 4" text-anchor="end">{{ valueLabel(tick) }}</text>
      </g>
      <path class="equipment-chart__axis" :d="`M${bounds.left} ${bounds.top}V${bounds.bottom}H${bounds.right}`" />
      <polygon class="equipment-chart__area" :points="`${bounds.left},${bounds.bottom} ${line} ${lastPoint.x},${bounds.bottom}`" />
      <polyline class="equipment-chart__line" :points="line" />
      <circle class="equipment-chart__point" :cx="lastPoint.x" :cy="lastPoint.y" r="4" />
      <text class="equipment-chart__value" :x="lastPoint.x - 8" :y="Math.max(12, lastPoint.y - 9)" text-anchor="end">{{ valueLabel(lastValue) }}</text>
      <text v-for="({ label, x }, index) in timeLabels" :key="index" :x="x" y="130" text-anchor="middle">{{ label }}</text>
    </svg>
    <p v-else class="hub-plate__empty">측정된 센서값이 없습니다.</p>
  </section>
</template>
