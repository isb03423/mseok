<script setup>
import { computed } from 'vue'
import { use } from 'echarts/core'
import { BarChart, LineChart, PieChart } from 'echarts/charts'
import { GridComponent, TooltipComponent } from 'echarts/components'
import { SVGRenderer } from 'echarts/renderers'
import VChart from 'vue-echarts'

use([BarChart, LineChart, PieChart, GridComponent, TooltipComponent, SVGRenderer])

const props = defineProps({ option: { type: Object, required: true } })
const initOptions = { renderer: 'svg' }

// ECharts 기본 emphasis는 색상 문자열의 밝기를 계산하는데 CSS 변수(var(--...))는 파싱하지 못해
// 호버 시 막대·선·도넛 조각 색이 사라집니다. 별도 강조 설정이 없는 시리즈는 기본 강조를 끕니다.
const safeOption = computed(() => {
  const series = props.option?.series
  if (!series) return props.option
  const disableDefaultEmphasis = (item) =>
    item?.emphasis ? item : { ...item, emphasis: { disabled: true } }
  return {
    ...props.option,
    series: Array.isArray(series)
      ? series.map(disableDefaultEmphasis)
      : disableDefaultEmphasis(series),
  }
})
</script>

<template>
  <!-- 콘솔의 집계 옵션을 받아 카드 크기가 바뀔 때 차트 크기도 맞춥니다. -->
  <VChart :option="safeOption" :init-options="initOptions" autoresize role="img" />
</template>
