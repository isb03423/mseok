<script setup>
import { computed, ref } from 'vue'
import { apiMessage } from '../api/client.js'
import { postData } from '../api/operations.js'
import { showToast } from '../utils/feedback.js'
import AppConfirmDialog from './AppConfirmDialog.vue'

const emit = defineEmits(['issued'])
const busy = ref(false)
const confirmVisit = ref(null)
const confirmError = ref('')
const completionTimes = new Map()
const active = computed(() => busy.value || Boolean(confirmVisit.value))

// 작성 화면과 발급 조회에서 같은 확인창을 엽니다. 작성 화면은 확인 후 방문 초안을 준비합니다.
function open(request) {
  if (active.value || !request) return
  confirmError.value = ''
  confirmVisit.value = { ...request }
}

defineExpose({ open, active })

// 재시도에 같은 소독 완료 시각과 방문 키를 사용해 중복 발급을 막습니다.
async function confirmIssue() {
  if (busy.value || !confirmVisit.value) return
  const row = confirmVisit.value
  busy.value = true
  confirmError.value = '';
  try {
    // 호출자가 시연 발급 함수를 제공하면 같은 확인창에서 모의 응답을 받습니다.
    let issued
    if (row.issue) {
      issued = await row.issue()
    } else {
      row.id ??= await row.prepare()
      const completedAt = completionTimes.get(row.id) ?? new Date().toISOString()
      completionTimes.set(row.id, completedAt)
      issued = await postData('/hub/visits/' + row.id + '/disinfection-completion', {
        completedAt, idempotencyKey: 'web-visit-' + row.id,
        ...(row.driverName ? { driverName: row.driverName } : {}),
        ...(row.driverPhone ? { driverPhone: row.driverPhone } : {}),
        ...(row.vehicleType ? { vehicleType: row.vehicleType } : {}),
        ...(row.routeFrom ? { routeFrom: row.routeFrom } : {}),
        ...(row.routeTo ? { routeTo: row.routeTo } : {}),
        // 선택된 소독내용이 있을 때만 완료 요청의 필증 비고에 전달합니다.
        ...(row.disinfectionNote ? { disinfectionNote: row.disinfectionNote } : {}),
        ...(row.disinfectionZoneType ? { disinfectionZoneType: row.disinfectionZoneType } : {}),
        ...(row.regionName ? { regionName: row.regionName } : {}),
      })
      completionTimes.delete(row.id)
    }
    emit('issued', issued)
    confirmVisit.value = null
    // 확인창이 닫힌 뒤에 결과를 알리면 토스트가 확인창 뒤에 가려지지 않습니다.
    showToast(`소독필증을 발급했습니다. (${issued.certificateNo})`);
  } catch (error) {
    confirmError.value = apiMessage(error, '필증을 발급하지 못했습니다. 방문 및 소독 기록을 확인해 주세요.');
  } finally {
    busy.value = false
  }
}

</script>

<template>
  <AppConfirmDialog
    :model-value="Boolean(confirmVisit)"
    title="소독 완료 및 필증 발급"
    confirm-text="완료 확인 및 발급"
    :busy="busy"
    busy-label="소독필증 발급 중"
    :error="confirmError"
    @update:model-value="!$event && (confirmVisit = null)"
    @confirm="confirmIssue"
  >
    <p>{{ confirmVisit?.plate }} 차량의 소독 완료를 확인하고 필증을 발급하시겠습니까?</p>
  </AppConfirmDialog>
</template>
