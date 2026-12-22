<!-- 관리자 전용 사용자 관리 화면. 사용자 조회·추가 및 관리 권한 변경 -->

<script setup>
import { computed, reactive, ref } from 'vue'
import { ElTableColumn } from 'element-plus'
import { Plus, Search, Users } from 'lucide-vue-next'
import AppDataTable from '../components/AppDataTable.vue'
import AppConfirmDialog from '../components/AppConfirmDialog.vue'
import ApiQueryStatus from '../components/ApiQueryStatus.vue'
import { useApiQuery } from '../composables/useApiQuery.js'
import { accountApiMessage } from '../api/auth.js'
import { ADMIN_ACCOUNT_ROLES } from '../api/adminDemoAuth.js'
import { formatAdminPhone, updateAdminPhoneInput } from '../utils/adminPhone.js'
import { showToast } from '../utils/feedback.js'

const props = defineProps({
  management: { type: Object, default: null },
  accountId: { type: String, default: '' },
})
const serverMode = Boolean(props.management?.hubs)
const demoUsers = ref(serverMode ? [] : props.management?.list() ?? [])
const directory = useApiQuery(() => serverMode, (_, signal) => props.management.list(signal))
const hubs = useApiQuery(() => serverMode, (_, signal) => props.management.hubs(signal))
const users = computed(() => serverMode ? directory.data.value ?? [] : demoUsers.value)
const busy = ref(false)
const initialFilters = { role: '', organization: '', field: 'all', query: '' }
const filterDraft = reactive({ ...initialFilters })
const filters = ref({ ...initialFilters })
const organizations = computed(() =>
  [...new Set(users.value.map((user) => user.organization).filter(Boolean))].sort((a, b) => a.localeCompare(b, 'ko')),
)

// 조회 버튼을 누른 조건으로만 목록을 필터링하고, 전화번호는 하이픈 없이도 검색할 수 있습니다.
const filteredUsers = computed(() => {
  const { role, organization, field, query } = filters.value
  const keyword = query.toLocaleLowerCase()
  const phoneKeyword = keyword.replace(/[-\s]/g, '')
  return users.value.filter((user) => {
    if (role && user.role !== role) return false
    if (organization && user.organization !== organization) return false
    if (!keyword) return true
    const matches = {
      id: user.id.toLocaleLowerCase().includes(keyword),
      name: user.name.toLocaleLowerCase().includes(keyword),
      phone: /^\d+$/.test(phoneKeyword) && String(user.phone ?? '').replace(/\D/g, '').includes(phoneKeyword),
    }
    return field === 'all' ? Object.values(matches).some(Boolean) : matches[field]
  })
})

function search() {
  filters.value = { ...filterDraft }
  if (serverMode) directory.retry()
}

function resetFilters() {
  Object.assign(filterDraft, initialFilters)
  search()
}
const dialog = ref('')
const draft = reactive({ id: '', userId: null, facilityId: null, name: '', phone: '', organization: '', role: '', password: '', confirmation: '' })
const error = ref('')

// 사용자 추가와 권한 변경에 필요한 입력값만 각각 채웁니다.
function openCreate() {
  Object.assign(draft, { id: '', userId: null, facilityId: null, name: '', phone: '', organization: '', role: '', password: '', confirmation: '' })
  error.value = ''
  dialog.value = 'create'
}

function openRoleChange(user) {
  Object.assign(draft, { id: user.id, userId: user.userId, facilityId: user.facilityId ?? null, name: user.name, role: user.role, password: '', confirmation: '' })
  error.value = ''
  dialog.value = 'role'
}

function closeDialog() {
  if (busy.value) return
  dialog.value = ''
  draft.password = ''
  draft.confirmation = ''
  error.value = ''
}

function updatePhone(event) {
  draft.phone = updateAdminPhoneInput(event)
}

async function submit() {
  if (busy.value) return
  error.value = ''
  if (!draft.role) {
    error.value = '관리 권한을 선택해 주세요.'
    return
  }
  const requiresHub = serverMode && draft.role === 'HUB_ADMIN'
  if (requiresHub && !draft.facilityId) {
    error.value = '담당 거점소독시설을 선택해 주세요.'
    return
  }
  const creating = dialog.value === 'create'
  if (creating) {
    const phone = draft.phone.replaceAll('-', '')
    if (!draft.id || !draft.name || (!requiresHub && !draft.organization) || !/^010[0-9]{8}$/.test(phone) || !draft.password) {
      error.value = '아이디, 이름, 전화번호, 소속 기관 / 시설과 초기 비밀번호를 모두 올바르게 입력해 주세요.'
      return
    }
    if (draft.password !== draft.confirmation) {
      error.value = '초기 비밀번호와 재입력 값이 일치하지 않습니다.'
      return
    }
  }
  busy.value = true
  try {
    const payload = { ...draft, phone: draft.phone.replaceAll('-', '') }
    if (serverMode) {
      if (creating) await props.management.create(payload)
      else await props.management.changeRole(draft.userId, draft.role, draft.facilityId)
      directory.retry()
    } else {
      if (creating) props.management.create(payload)
      else props.management.changeRole(draft.id, draft.role)
      demoUsers.value = props.management.list()
    }
    showToast(creating ? '사용자가 추가되었습니다.' : '관리 권한이 변경되었습니다.')
    busy.value = false
    closeDialog()
  } catch (failure) {
    error.value = serverMode ? accountApiMessage(failure, '사용자 정보를 저장하지 못했습니다.') : failure.message
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="vehicle-register vehicle-register--fill-results admin-user-management">
    <p class="overview-intro">관리자 계정을 추가하고 사용자별 관리 권한을 설정할 수 있습니다.</p>
    <!-- 차량 등록 조회에서 사용하는 카드와 검색 컨트롤을 사용자 목록에도 동일하게 적용합니다. -->
    <form
      class="vehicle-register__card vehicle-register__filters vehicle-register__filters--registration"
      aria-label="사용자 조회조건"
      @submit.prevent="search"
    >
      <div class="vehicle-register__filter-row vehicle-register__filter-row--users">
        <h2 class="vehicle-register__filter-title"><Search aria-hidden="true" />조회조건</h2>
        <select v-model="filterDraft.role" aria-label="관리 권한 조회">
          <option value="">전체 관리 권한</option>
          <option v-for="(label, role) in ADMIN_ACCOUNT_ROLES" :key="role" :value="role">{{ label }}</option>
        </select>
        <select v-model="filterDraft.organization" aria-label="소속 기관 / 시설 조회">
          <option value="">전체 소속 기관 / 시설</option>
          <option v-for="organization in organizations" :key="organization">{{ organization }}</option>
        </select>
        <select v-model="filterDraft.field" aria-label="검색 항목">
          <option value="all">전체 검색 항목</option>
          <option value="id">아이디</option>
          <option value="name">이름</option>
          <option value="phone">전화번호</option>
        </select>
      </div>
      <div class="vehicle-register__search-row vehicle-register__search-row--users">
        <label class="vehicle-register__plate-search">
          <Search aria-hidden="true" />
          <input
            v-model.trim="filterDraft.query"
            type="search"
            aria-label="사용자 검색"
            placeholder="아이디, 이름 또는 전화번호를 입력하세요."
          />
        </label>
        <button class="vehicle-register__submit" type="submit" :disabled="directory.pending.value || busy">조회</button>
        <button class="vehicle-register__reset" type="button" :disabled="directory.pending.value || busy" @click="resetFilters">초기화</button>
      </div>
    </form>

    <section class="vehicle-register__card vehicle-register__results" aria-labelledby="admin-users-title">
      <header class="flex flex-wrap items-center justify-between gap-3 mb-2">
        <h2 id="admin-users-title" class="flex items-center gap-2">
          <Users :size="20" aria-hidden="true" />
          사용자 목록 <small>(전체 {{ users.length }}명 · 조회 {{ filteredUsers.length }}명)</small>
        </h2>
        <button
          class="vehicle-register__submit flex items-center gap-2"
          type="button"
          :disabled="!management || directory.pending.value || Boolean(directory.error.value) || hubs.pending.value || Boolean(hubs.error.value)"
          @click="openCreate"
        >
          <Plus :size="18" aria-hidden="true" />
          사용자 추가
        </button>
      </header>
      <ApiQueryStatus :pending="directory.pending.value" :error="directory.error.value"
        label="사용자 목록 조회 중" @retry="directory.retry" />
      <ApiQueryStatus :pending="hubs.pending.value" :error="hubs.error.value"
        label="거점소독시설 조회 중" @retry="hubs.retry" />
      <div class="app-grid-body vehicle-register__table">
        <AppDataTable
          :data="filteredUsers"
          row-key="id"
          aria-label="사용자 목록"
          height="100%"
          :empty-text="users.length ? '조회 조건에 맞는 사용자가 없습니다.' : '등록된 사용자가 없습니다.'"
        >
          <ElTableColumn prop="id" label="아이디" min-width="120" />
          <ElTableColumn prop="name" label="이름" min-width="110" />
          <ElTableColumn label="전화번호" min-width="135">
            <template #default="{ row }">{{ formatAdminPhone(row.phone) || '—' }}</template>
          </ElTableColumn>
          <ElTableColumn label="관리 권한" min-width="160">
            <template #default="{ row }">
              <span class="vehicle-register__badge">{{ ADMIN_ACCOUNT_ROLES[row.role] }}</span>
            </template>
          </ElTableColumn>
          <ElTableColumn prop="organization" label="소속 기관 / 시설" min-width="170" />
          <ElTableColumn label="관리" width="118" align="center">
            <template #default="{ row }">
              <span v-if="row.id === accountId">현재 계정</span>
              <button v-else type="button" class="vehicle-register__reset" :disabled="hubs.pending.value || Boolean(hubs.error.value)" @click="openRoleChange(row)">
                권한 변경
              </button>
            </template>
          </ElTableColumn>
        </AppDataTable>
      </div>
    </section>

    <AppConfirmDialog
      v-if="dialog"
      :model-value="true"
      :title="dialog === 'create' ? '사용자 추가' : '관리 권한 변경'"
      :confirm-text="dialog === 'create' ? '추가' : '변경'"
      :error="error"
      :busy="busy"
      busy-label="사용자 정보 저장 중"
      @confirm="submit"
      @cancel="closeDialog"
    >
      <form class="admin-account-setup flex flex-col gap-3" @submit.prevent="submit">
        <template v-if="dialog === 'create'">
          <label class="admin-auth__field">
            아이디
            <input v-model.trim="draft.id" autocomplete="off" placeholder="로그인 아이디" maxlength="50" :disabled="busy" required />
          </label>
          <label class="admin-auth__field">
            이름
            <input v-model.trim="draft.name" autocomplete="off" placeholder="이름 입력" maxlength="50" :disabled="busy" required />
          </label>
          <label class="admin-auth__field">
            전화번호
            <input
              :value="draft.phone"
              type="tel"
              inputmode="numeric"
              placeholder="010-1234-5678"
              :disabled="busy"
              @input="updatePhone"
              required
            />
          </label>
          <label v-if="!serverMode" class="admin-auth__field">
            소속 기관 / 시설
            <input v-model.trim="draft.organization" placeholder="소속 기관 또는 시설명" :disabled="busy" required />
          </label>
        </template>
        <p v-else>{{ draft.name }} ({{ draft.id }})</p>
        <label class="admin-auth__field">
          관리 권한
          <select v-model="draft.role" :disabled="busy" required>
            <option value="" disabled>관리 권한 선택</option>
            <option v-for="(label, role) in ADMIN_ACCOUNT_ROLES" :key="role" :value="role">{{ label }}</option>
          </select>
        </label>
        <label v-if="serverMode && draft.role === 'HUB_ADMIN'" class="admin-auth__field">
          담당 거점소독시설
          <select v-model="draft.facilityId" required :disabled="busy">
            <option :value="null" disabled>담당 시설 선택</option>
            <option v-for="hub in hubs.data.value || []" :key="hub.facilityId" :value="hub.facilityId">
              {{ hub.facilityName }}{{ hub.region ? ' (' + hub.region + ')' : '' }}
            </option>
          </select>
        </label>
        <label v-if="serverMode && dialog === 'create' && draft.role === 'CONTROL_ADMIN'" class="admin-auth__field">
          소속 기관
          <input v-model.trim="draft.organization" placeholder="소속 기관명" maxlength="100" required :disabled="busy" />
        </label>
        <template v-if="dialog === 'create'">
          <label class="admin-auth__field">
            초기 비밀번호
            <input v-model="draft.password" type="password" autocomplete="new-password" :disabled="busy" required />
          </label>
          <label class="admin-auth__field">
            비밀번호 재입력
            <input v-model="draft.confirmation" type="password" autocomplete="new-password" :disabled="busy" required />
          </label>
        </template>
      </form>
    </AppConfirmDialog>
  </div>
</template>
