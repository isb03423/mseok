<script setup>
import { use } from 'echarts/core'
import { BarChart, LineChart, PieChart } from 'echarts/charts'
import { GridComponent, TooltipComponent } from 'echarts/components'
import { SVGRenderer } from 'echarts/renderers'
import VChart from 'vue-echarts'

use([BarChart, LineChart, PieChart, GridComponent, TooltipComponent, SVGRenderer])

defineProps({ option: { type: Object, required: true } })
const initOptions = { renderer: 'svg' }
</script>

<template>
  <!-- 콘솔의 집계 옵션을 받아 카드 크기가 바뀔 때 차트 크기도 맞춥니다. -->
  <VChart :option="option" :init-options="initOptions" autoresize role="img" />
</template>
