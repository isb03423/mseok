<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { Clock, MapPin, Navigation } from 'lucide-vue-next'
import { apiMessage } from '../api/client.js'
import { finishTravelPlan, loadTravelPlans, startTravelPlan } from '../api/driver.js'
import { displayDateTime } from '../api/operations.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import { showToast } from '../utils/feedback.js'
import ApiQueryStatus from './ApiQueryStatus.vue'

const props = defineProps({ vehicles: { type: Array, required: true }, demoApi: { type: Object, default: null } })
const emit = defineEmits(['register', 'close'])
const busy = ref(false)
const draft = reactive({ vehicleId: '', routeFrom: '', routeTo: '' })
const demoPlans = ref(props.demoApi?.listTravelPlans() ?? [])
const query = useApiQuery(() => !props.demoApi, (_, signal) => loadTravelPlans(signal))
const plans = computed(() => props.demoApi ? demoPlans.value : query.data.value ?? [])
const availableVehicles = computed(() => props.vehicles.filter((vehicle) =>
  ['등록', '등록 완료'].includes(vehicle.status) || plans.value.some((plan) => plan.vehicleId === vehicle.id)))
watch(availableVehicles, (vehicles) => {
  if (!vehicles.some(({ id }) => id === draft.vehicleId)) draft.vehicleId = vehicles[0]?.id ?? ''
}, { immediate: true })
const activePlan = computed(() => plans.value.find((plan) => plan.vehicleId === draft.vehicleId))
watch(() => draft.vehicleId, () => { draft.routeFrom = ''; draft.routeTo = '' })

async function save() {
  if (busy.value || activePlan.value || !draft.vehicleId) return
  const payload = { routeFrom: draft.routeFrom.trim(), routeTo: draft.routeTo.trim() }
  if (!payload.routeFrom || !payload.routeTo) {
    showToast('출발지와 목적지를 입력해 주세요.', 'warning')
    return
  }
  busy.value = true
  try {
    const saved = await (props.demoApi ? props.demoApi.startTravelPlan(draft.vehicleId, payload)
      : startTravelPlan(draft.vehicleId, payload))
    if (props.demoApi) demoPlans.value = props.demoApi.listTravelPlans()
    else query.data.value = [...plans.value.filter((plan) => plan.vehicleId !== saved.vehicleId), saved]
    draft.routeFrom = ''; draft.routeTo = ''
    showToast('이동경로를 등록했습니다. 차량 관제가 시작됩니다.')
  } catch (error) {
    showToast(apiMessage(error, '이동경로를 등록하지 못했습니다.'), 'error')
    query.refresh()
  } finally {
    busy.value = false
  }
}

async function finish() {
  const plan = activePlan.value
  if (busy.value || !plan) return
  busy.value = true
  try {
    if (props.demoApi) {
      props.demoApi.finishTravelPlan(plan.vehicleId)
      demoPlans.value = props.demoApi.listTravelPlans()
    } else {
      await finishTravelPlan(plan.vehicleId, plan.planId)
      query.data.value = plans.value.filter(({ planId }) => planId !== plan.planId)
    }
    showToast('운행을 종료했습니다.')
  } catch (error) {
    showToast(apiMessage(error, '운행을 종료하지 못했습니다.'), 'error')
    query.refresh()
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <ApiQueryStatus v-if="query.pending.value || query.error.value" :pending="query.pending.value"
    :error="query.error.value" @retry="query.retry" />
  <div v-else-if="!availableVehicles.length" class="driver-intro">
    <h2>등록된 차량이 없습니다.</h2>
    <p>운행할 차량을 먼저 등록해 주세요.</p>
    <button class="admin-auth__action" type="button" @click="emit('register')">차량 등록</button>
  </div>
  <form v-else class="admin-auth__identity driver-registration" method="post" @submit.prevent="save">
    <label class="admin-auth__field" for="travel-vehicle">운행 차량 *</label>
    <select id="travel-vehicle" v-model="draft.vehicleId" name="vehicleId" :disabled="busy" required>
      <option v-for="vehicle in availableVehicles" :key="vehicle.id" :value="vehicle.id">{{ vehicle.plate }}</option>
    </select>
    <template v-if="activePlan">
      <section class="driver-travel-plan" aria-label="등록된 이동경로">
        <h2><Navigation aria-hidden="true" /> 운행 등록 완료</h2>
        <dl>
          <div><dt><MapPin aria-hidden="true" /> 출발지</dt><dd>{{ activePlan.routeFrom }}</dd></div>
          <div><dt><MapPin aria-hidden="true" /> 목적지</dt><dd>{{ activePlan.routeTo }}</dd></div>
          <div><dt><Clock aria-hidden="true" /> 등록 시각</dt><dd>{{ displayDateTime(activePlan.startedAt) }}</dd></div>
        </dl>
        <p>운행 종료 전까지 차량 GPS 관제가 진행됩니다.</p>
      </section>
      <button class="admin-auth__action admin-auth__action--secondary" type="button" :disabled="busy"
        @click="finish">운행 종료</button>
    </template>
    <template v-else>
      <label class="admin-auth__field" for="travel-from">출발지 *
        <input id="travel-from" v-model.trim="draft.routeFrom" name="routeFrom" required maxlength="100"
          placeholder="출발할 장소 또는 주소" :disabled="busy" />
      </label>
      <label class="admin-auth__field" for="travel-to">목적지 *
        <input id="travel-to" v-model.trim="draft.routeTo" name="routeTo" required maxlength="100"
          placeholder="도착할 장소 또는 주소" :disabled="busy" />
      </label>
      <p class="driver-note">거점소독시설 방문 전에 이동경로를 등록하면 GPS 관제가 시작됩니다.</p>
      <button class="admin-auth__action" type="submit" :disabled="busy">이동경로 등록 및 운행 시작</button>
    </template>
  </form>
  <button class="admin-auth__back" type="button" :disabled="busy" @click="emit('close')">운전자 서비스로</button>
</template>
