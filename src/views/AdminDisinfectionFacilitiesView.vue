<!-- 관리자의 거점소독시설 현황 화면 -->

<script setup>
import { CircleCheck, House, TriangleAlert, Truck, Wrench } from 'lucide-vue-next'
import {
  ADMIN_DISINFECTION_FACILITIES,
  ADMIN_DISINFECTION_TOTALS,
  FACILITY_STATES,
} from '../api/adminDisinfectionFacilityDemo.js'
import AdminFacilityStatus from '../components/AdminFacilityStatus.vue'

// 전체 시설 수와 정상 운영률은 상태별 집계에서 계산합니다. 값이 바뀌면 함께 갱신됩니다.
const totals = ADMIN_DISINFECTION_TOTALS
const total = Object.values(totals).reduce((sum, count) => sum + count, 0)
const stats = [
  { title: '전체 시설', count: total, icon: Truck, tone: 'normal' },
  {
    title: '정상 운영',
    count: totals.normal,
    icon: CircleCheck,
    tone: 'normal',
    rate: total ? ((totals.normal / total) * 100).toFixed(1) + '%' : '0.0%',
  },
  { title: '점검 중', count: totals.inspection, icon: Wrench, tone: 'inspection' },
  { title: '운영 중단', count: totals.stopped, icon: TriangleAlert, tone: 'stopped' },
]

// 거점소독시설에 해당하는 이름과 집계 단위를 공통 시설 화면에 전달합니다.
const config = {
  entity: '거점소독시설',
  emptySubject: '시설이',
  description: '전국 거점소독시설의 운영 상태와 소독 처리 현황을 확인합니다.',
  nameColumn: '시설명',
  countColumn: '금일 소독 건수',
  searchLabel: '시설명 검색',
  countUnit: '건',
  showLegend: true,
}
const items = ADMIN_DISINFECTION_FACILITIES.map((item) => ({ ...item, count: item.disinfections }))
</script>

<template>
  <AdminFacilityStatus
    class="facility-overview--fill"
    :config="config"
    :stats="stats"
    :items="items"
    :states="FACILITY_STATES"
    :marker-icon="House"
  />
</template>
