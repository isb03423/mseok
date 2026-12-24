<!-- 통합관리자의 축산관계시설 관리자 사전 등록. 로그인 아이디가 없는 계정이라 관리자 표와 나눕니다. -->

<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElTableColumn } from 'element-plus'
import { Plus, Users } from 'lucide-vue-next'
import AppConfirmDialog from './AppConfirmDialog.vue'
import AppDataTable from './AppDataTable.vue'
import AppPagination from './AppPagination.vue'
import ApiQueryStatus from './ApiQueryStatus.vue'
import { useApiQuery } from '../composables/useApiQuery.js'
import { accountApiMessage } from '../api/auth.js'
import { isDemoMode } from '../api/client.js'
import { formatAdminPhone, updateAdminPhoneInput } from '../utils/adminPhone.js'
import { showToast } from '../utils/feedback.js'

const props = defineProps({ management: { type: Object, required: true } })
const PAGE_SIZE = 10
const directory = useApiQuery(() => true, (_, signal) => props.management.list(signal))
const facilities = useApiQuery(() => true, (_, signal) => props.management.facilities(signal))
const managers = computed(() => directory.data.value ?? [])
const page = ref(1)
const pageCount = computed(() => Math.max(1, Math.ceil(managers.value.length / PAGE_SIZE)))
const rows = computed(() => managers.value.slice((page.value - 1) * PAGE_SIZE, page.value * PAGE_SIZE))
watch(pageCount, (count) => { if (page.value > count) page.value = count })

// create, facility, deactivate 중 열린 창입니다.
const dialog = ref('')
const draft = reactive({ userId: null, name: '', phone: '', facilityId: '' })
const error = ref('')
const busy = ref(false)
const TITLES = { create: ['축산관계시설 관리자 등록', '등록'], facility: ['담당 시설 변경', '변경'], deactivate: ['사용 중지', '사용 중지'] }
const failureMessage = (failure) =>
  isDemoMode() ? failure.message : accountApiMessage(failure, '관리자 정보를 저장하지 못했습니다.')

function open(kind, manager) {
  Object.assign(draft, { userId: manager?.userId ?? null, name: manager?.userName ?? '', phone: '',
    facilityId: manager?.facilityId ?? '' })
  error.value = ''
  dialog.value = kind
}

function closeDialog() {
  if (!busy.value) dialog.value = ''
}

// 중복 요청을 막고, 성공하면 창을 닫은 뒤 목록을 다시 읽습니다.
async function save(request, done, onError) {
  if (busy.value) return
  busy.value = true
  try {
    await request()
    showToast(done)
    dialog.value = ''
    directory.refresh()
  } catch (failure) {
    onError(failureMessage(failure))
  } finally {
    busy.value = false
  }
}

function submit() {
  error.value = ''
  const showError = (message) => { error.value = message }
  if (dialog.value === 'deactivate') {
    return save(() => props.management.update(draft.userId, { active: false }), '사용을 중지했습니다.', showError)
  }
  // 사용 중지된 시설처럼 선택 목록에 없는 값은 보내지 않습니다.
  const facility = facilities.data.value?.find((item) => item.facilityId === draft.facilityId)
  if (dialog.value === 'facility') {
    if (!facility) return showError('담당 축산관계시설을 선택해 주세요.')
    return save(() => props.management.update(draft.userId, { facilityId: facility.facilityId }),
      '담당 시설을 변경했습니다.', showError)
  }
  const phone = draft.phone.replaceAll('-', '')
  if (!draft.name) return showError('이름을 입력해 주세요.')
  if (!/^010[0-9]{8}$/.test(phone)) return showError('전화번호는 010으로 시작하는 11자리로 입력해 주세요.')
  if (!facility) return showError('담당 축산관계시설을 선택해 주세요.')
  return save(() => props.management.create({ userName: draft.name, phone, facilityId: facility.facilityId }),
    '축산관계시설 관리자를 등록했습니다.', showError)
}

const reactivate = (manager) => save(() => props.management.update(manager.userId, { active: true }),
  '다시 사용하도록 변경했습니다.', (message) => showToast(message, 'error'))
</script>

<template>
  <section class="vehicle-register__card vehicle-register__results" aria-labelledby="livestock-managers-title">
    <header class="flex flex-wrap items-center justify-between gap-3 mb-2">
      <h2 id="livestock-managers-title" class="flex items-center gap-2">
        <Users :size="20" aria-hidden="true" />
        축산관계시설 관리자 <small>(전체 {{ managers.length }}명)</small>
      </h2>
      <button
        class="vehicle-register__submit flex items-center gap-2"
        type="button"
        :disabled="directory.pending.value || facilities.pending.value || Boolean(facilities.error.value)"
        @click="open('create')"
      >
        <Plus :size="18" aria-hidden="true" />
        관리자 등록
      </button>
    </header>
    <ApiQueryStatus :pending="directory.pending.value" :error="directory.error.value"
      label="축산관계시설 관리자 조회 중" @retry="directory.retry" />
    <ApiQueryStatus :pending="facilities.pending.value" :error="facilities.error.value"
      label="축산관계시설 조회 중" @retry="facilities.retry" />
    <div class="app-grid-body vehicle-register__table">
      <AppDataTable :data="rows" row-key="userId" aria-label="축산관계시설 관리자 목록" height="100%"
        empty-text="등록된 축산관계시설 관리자가 없습니다.">
        <ElTableColumn prop="userName" label="이름" min-width="110" />
        <ElTableColumn label="전화번호" min-width="135">
          <template #default="{ row }">{{ formatAdminPhone(row.phone) || '—' }}</template>
        </ElTableColumn>
        <ElTableColumn prop="facilityName" label="담당 시설" min-width="170" />
        <ElTableColumn label="상태" width="105">
          <template #default="{ row }">
            <span class="facility-overview__badge"
              :class="row.active ? 'facility-tone--normal' : 'facility-tone--stopped'">
              {{ row.active ? '사용 중' : '사용 중지' }}
            </span>
          </template>
        </ElTableColumn>
        <ElTableColumn label="관리" width="220" align="center">
          <template #default="{ row }">
            <div class="flex justify-center gap-2">
              <button type="button" class="vehicle-register__reset" :disabled="busy || Boolean(facilities.error.value)"
                @click="open('facility', row)">시설 변경</button>
              <button v-if="row.active" type="button" class="vehicle-register__reset" :disabled="busy"
                @click="open('deactivate', row)">사용 중지</button>
              <button v-else type="button" class="vehicle-register__reset" :disabled="busy"
                @click="reactivate(row)">다시 사용</button>
            </div>
          </template>
        </ElTableColumn>
      </AppDataTable>
    </div>
    <AppPagination :current-page="page" :page-count="pageCount" label="축산관계시설 관리자 목록 페이지"
      @change="page = $event" />
  </section>

  <AppConfirmDialog
    v-if="dialog"
    :model-value="true"
    :title="TITLES[dialog][0]"
    :confirm-text="TITLES[dialog][1]"
    :confirm-tone="dialog === 'deactivate' ? 'danger' : 'primary'"
    :error="error"
    :busy="busy"
    busy-label="관리자 정보 저장 중"
    @confirm="submit"
    @cancel="closeDialog"
  >
    <p v-if="dialog === 'deactivate'">{{ draft.name }} 관리자의 사용을 중지할까요? 중지하면 로그인할 수 없습니다.</p>
    <form v-else class="admin-account-setup flex flex-col gap-3" @submit.prevent="submit">
      <template v-if="dialog === 'create'">
        <label class="admin-auth__field">
          이름
          <input v-model.trim="draft.name" aria-label="관리자 이름" autocomplete="off" placeholder="이름 입력"
            maxlength="50" :disabled="busy" required />
        </label>
        <label class="admin-auth__field">
          전화번호
          <input :value="draft.phone" aria-label="관리자 전화번호" type="tel" inputmode="numeric"
            placeholder="010-1234-5678" :disabled="busy" required
            @input="draft.phone = updateAdminPhoneInput($event)" />
        </label>
      </template>
      <p v-else>{{ draft.name }}</p>
      <label class="admin-auth__field">
        담당 축산관계시설
        <select v-model="draft.facilityId" aria-label="담당 축산관계시설" :disabled="busy" required>
          <option value="" disabled>시설 선택</option>
          <option v-for="facility in facilities.data.value ?? []" :key="facility.facilityId"
            :value="facility.facilityId">
            {{ facility.facilityName }}{{ facility.region ? ` (${facility.region})` : '' }}
          </option>
        </select>
      </label>
    </form>
  </AppConfirmDialog>
</template>
