<!-- 관리자의 통제초소현황 화면 -->

<script setup>
import { CircleCheck, ShieldCheck, TriangleAlert, Truck, Warehouse } from 'lucide-vue-next'
import {
  ADMIN_CHECKPOINT_TOTALS,
  ADMIN_CHECKPOINTS,
  CHECKPOINT_STATES,
} from '../api/adminCheckpointDemo.js'
import AdminFacilityStatus from '../components/AdminFacilityStatus.vue'

// 초소 수와 운영률은 운영 중인 수와 중단된 수에서 계산합니다. 금일 통과 차량은 단위를 대로 표시합니다.
const { operating, stopped, passed } = ADMIN_CHECKPOINT_TOTALS
const total = operating + stopped
const stats = [
  { title: '전체 초소', count: total, icon: Truck, tone: 'normal' },
  {
    title: '운영 중',
    count: operating,
    icon: CircleCheck,
    tone: 'normal',
    rate: total ? ((operating / total) * 100).toFixed(1) + '%' : '0.0%',
  },
  { title: '운영 중단', count: stopped, icon: TriangleAlert, tone: 'stopped' },
  { title: '금일 통과', count: passed, unit: '대', icon: ShieldCheck, tone: 'normal' },
]

// 헤더, 지도, 표의 배치는 공통 컴포넌트를 쓰고 이 파일에는 초소 전용 문구와 데이터만 둡니다.
const config = {
  entity: '통제초소',
  emptySubject: '초소가',
  description: '전국 통제초소의 운영 상태 및 차량 통과 현황을 확인합니다.',
  nameColumn: '초소명',
  countColumn: '통과 차량 수',
  searchLabel: '초소명 검색',
  countUnit: '대',
  showLegend: true,
  variant: 'facility-overview--checkpoint',
}
</script>

<template>
  <!-- 공통 시설 화면의 높이 설정으로 지도와 초소 목록의 하단을 맞춥니다. -->
  <AdminFacilityStatus
    class="facility-overview--fill"
    :config="config"
    :stats="stats"
    :items="ADMIN_CHECKPOINTS"
    :states="CHECKPOINT_STATES"
    :marker-icon="Warehouse"
  />
</template>
