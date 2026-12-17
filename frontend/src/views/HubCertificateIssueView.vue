<!-- 거점소독시설관리자의 소독필증 발급조회 화면 -->

<script setup>
import { computed, nextTick, reactive, ref, watch } from 'vue'
import {
  CircleCheck,
  ClipboardCheck,
  Clock3,
  Download,
  FileText,
  List,
  RotateCcw,
  Search,
} from 'lucide-vue-next'
import { ElTableColumn } from 'element-plus'
import DisinfectionCertificate from '../components/DisinfectionCertificate.vue'
import {
  createHubDemoCertificateRows,
  demoCertificateNumber,
  HUB_CERTIFICATE_TOTALS,
  HUB_ISSUING_FACILITY,
} from '../api/hubCertificateIssueDemo.js'
import { api, apiMessage, isDemoMode } from '../api/client.js'
import { datePart, displayDateTime, getData, postData, timePart, vehicleTypes } from '../api/operations.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import ApiQueryStatus from '../components/ApiQueryStatus.vue'
import AppConfirmDialog from '../components/AppConfirmDialog.vue'
import AppDataTable from '../components/AppDataTable.vue'
import AppPagination from '../components/AppPagination.vue'
import InlineFeedback from '../components/InlineFeedback.vue';
import { showToast } from '../utils/feedback.js';
import { dailyChange } from '../utils/dailyChange.js';

const demoMode = isDemoMode()
const PAGE_SIZE = 10
const defaults = { from: demoMode ? '2026-12-10' : '', to: demoMode ? '2026-12-10' : '', completed: '', plate: '' }
const draft = reactive({ ...defaults })
const filters = ref({ ...defaults })
const items = ref(demoMode ? createHubDemoCertificateRows() : [])
const initialIssuedCount = items.value.filter((row) => row.certificate).length
const page = ref(1)
const selectedId = ref(items.value[0]?.id ?? '')
const checkedRows = reactive(new Map(items.value.slice(0, 1).map((row) => [row.id, row])))
const rangeError = ref('')
const confirmError = ref('');
const fmt = new Intl.NumberFormat('ko-KR')
const busy = ref(false)
const confirmVisit = ref(null)
const printedDetails = ref(null)

function serverFilters() {
  const { from, to, completed, plate } = filters.value
  return { fromDate: from, toDate: to, completed: ({ yes: 'Y', no: 'N' })[completed] ?? 'ALL', plateNumber: plate }
}

// 거점 API는 토큰에 연결된 시설의 방문만 반환합니다. 목록의 방문 ID와 발급 후 필증 ID를 구분합니다.
const listing = useApiQuery(() => !demoMode && ({
  ...serverFilters(), page: page.value - 1, size: PAGE_SIZE,
}), (params, signal) => getData('/hub/disinfection-certificates', params, signal))

// 발급할 때는 시연 목록만 바꿉니다. 위 집계는 시안 수치에 이번 화면에서 새로 발급한 건을 더해 표시합니다.
const issuedCount = computed(
  () => items.value.filter((row) => row.certificate).length - initialIssuedCount,
)
const sampleKpis = computed(() => [
  {
    title: '금일 소독 완료',
    value: HUB_CERTIFICATE_TOTALS.disinfected,
    unit: '대',
    delta: '+32대 (+12.7%)',
    icon: ClipboardCheck,
  },
  {
    title: '금일 필증 발급',
    value: HUB_CERTIFICATE_TOTALS.issued + issuedCount.value,
    unit: '건',
    delta: '+32건 (+12.7%)',
    icon: FileText,
  },
  {
    title: '유효 필증 (전체)',
    value: HUB_CERTIFICATE_TOTALS.valid + issuedCount.value,
    unit: '건',
    icon: CircleCheck,
  },
  {
    title: '만료 예정 (7일 이내)',
    value: HUB_CERTIFICATE_TOTALS.expiring,
    unit: '건',
    icon: Clock3,
    alert: true,
  },
])
const kpis = computed(() => {
    if (demoMode) {
        return sampleKpis.value.map((item) => ({
            ...item,
            deltaText: item.delta ? `▲ 전일 대비 ${item.delta}` : '',
            deltaTone: 'up',
        }));
    }
    const data = listing.data.value?.summary;
    // 로딩 중에도 상단 소독필증 발급 집계 카드 4개를 유지해 레이아웃 이동을 막습니다.
    if (!data) {
        return sampleKpis.value.map((item) => ({
            ...item,
            value: null,
            deltaText: item.delta ? '전일 대비 —' : '',
            deltaTone: 'neutral',
        }));
    }
    const values = [data.todayCompletedCount, data.todayIssuedCount, data.validTotalCount, data.expiringIn7DaysCount];
    const changes = [data.todayCompletedDiff, data.todayIssuedDiff];
    return sampleKpis.value.map((item, index) => {
        const diff = changes[index];
        // 전일 대비 증감 부호에 맞춰 화살표와 상태색을 함께 구분합니다.
        const hasDiff = Number.isFinite(diff);
        return {
            ...item,
            value: values[index],
            deltaText: hasDiff ? dailyChange(values[index], diff, item.unit) : '',
            deltaTone: !hasDiff || diff === 0 ? 'neutral' : diff > 0 ? 'up' : 'down',
        };
    });
});

// 검색 조건을 수정하는 중에는 목록을 유지합니다. 조회 버튼을 누른 값만 필터에 반영합니다.
const normalizePlate = (value) => value.replace(/\s/g, '')
const results = computed(() =>
  items.value.filter((row) => {
    const { from, to, completed, plate } = filters.value
    return (
      (!from || row.date >= from) &&
      (!to || row.date <= to) &&
      (!completed || row.completed === (completed === 'yes')) &&
      (!plate || normalizePlate(row.plate).includes(normalizePlate(plate)))
    )
  }),
)
const totalPages = computed(() => Math.max(1, demoMode ? Math.ceil(results.value.length / PAGE_SIZE) : listing.data.value?.pageInfo.totalPages ?? 1))
const pageRows = computed(() =>
  demoMode ? results.value.slice((page.value - 1) * PAGE_SIZE, page.value * PAGE_SIZE)
    : listing.data.value?.items.map((item) => ({
      id: item.visitId, certificateId: item.certificateId, plate: item.plateNumber,
      purpose: vehicleTypes[item.vehicleType] ?? item.vehicleType ?? '—', certificate: item.certificateNo,
      completed: item.disinfectionCompleted, date: datePart(item.issuedAt), time: timePart(item.issuedAt),
      status: ({ VALID: '유효', EXPIRED: '만료', PENDING: '미발급' })[item.status] ?? '—',
    })) ?? [],
)
const selected = computed(
  () => pageRows.value.find((row) => row.id === selectedId.value) ?? pageRows.value[0],
)
const detail = useApiQuery(() => !demoMode && selected.value?.certificateId, (id, signal) =>
  getData('/hub/disinfection-certificates/' + id, {}, signal),
)
const selectedOnPage = computed(
  () => pageRows.value.filter((row) => checkedRows.has(row.id)).length,
)
// 여러 페이지에서 선택한 행을 보관합니다. 같은 행을 다시 조회하면 다운로드에도 최신 응답을 사용합니다.
watch(pageRows, (rows) => {
  for (const row of rows) {
    if (checkedRows.has(row.id)) checkedRows.set(row.id, row)
  }
})

function search() {
  if (draft.from && draft.to && draft.from > draft.to) {
    rangeError.value = '발급 시작일은 종료일보다 늦을 수 없습니다.'
    return
  }
  rangeError.value = ''
  if (!demoMode && Object.keys(defaults).some((key) => draft[key] !== filters.value[key])) {
    checkedRows.clear()
  }
  filters.value = { ...draft }
  changePage(1)
}

// 조회 조건을 초기값으로 되돌리고 첫 페이지부터 다시 조회합니다.
function resetFilters() {
  Object.assign(draft, defaults)
  rangeError.value = ''
  if (!demoMode) checkedRows.clear()
  filters.value = { ...defaults }
  changePage(1)
}

function changePage(nextPage) {
  page.value = nextPage
  selectedId.value = ''
  printedDetails.value = null
}

function refresh() {
  // 재조회는 현재 조건을 적용합니다. 이미 시연으로 발급한 기록은 화면을 떠날 때까지 남습니다.
  search()
  if (demoMode && !rangeError.value) showToast('발급 내역을 다시 조회했습니다.', 'info');
}

function selectItem(row) {
  selectedId.value = row.id
  printedDetails.value = null
}

function toggleChecked(row, checked) {
  if (checked) {
    checkedRows.set(row.id, row)
    selectItem(row)
  } else checkedRows.delete(row.id)
}

function togglePageChecks(checked) {
  for (const row of pageRows.value) {
    if (checked) checkedRows.set(row.id, row)
    else checkedRows.delete(row.id)
  }
}

// 이미 발급된 건은 같은 필증번호를 유지합니다. 미완료 기록에는 버튼을 비활성화합니다.
function issue(row) {
  if (!demoMode) {
    if (busy.value || row.certificate) return
    selectItem(row)
    confirmVisit.value = row
    confirmError.value = '';
    return
  }
  if (!row.completed) return
  selectItem(row)
  if (row.certificate) {
    showToast('이미 발급된 소독필증입니다. 재출력할 수 있습니다.', 'info');
    return
  }
  row.certificate = demoCertificateNumber(row)
  showToast('시연용 소독필증을 발급했습니다.');
}

// 확인을 눌렀을 때만 소독 완료와 발급 요청을 보냅니다. 재요청에도 같은 방문 키를 사용합니다.
async function confirmIssue() {
  if (busy.value || !confirmVisit.value) return
  const row = confirmVisit.value
  busy.value = true
  confirmError.value = '';
  try {
    const issued = await postData('/hub/visits/' + row.id + '/disinfection-completion', {
      completedAt: new Date().toISOString(), idempotencyKey: 'web-visit-' + row.id,
    })
    confirmVisit.value = null
    // 확인창이 닫힌 뒤에 결과를 알리면 토스트가 확인창 뒤에 가려지지 않습니다.
    showToast(`소독필증을 발급했습니다. (${issued.certificateNo})`);
    listing.retry()
  } catch (error) {
    confirmError.value = apiMessage(error, '필증을 발급하지 못했습니다. 방문 및 소독 기록을 확인해 주세요.');
  } finally {
    busy.value = false
  }
}

async function reprint(row) {
  if (!row.certificate || busy.value) return
  selectItem(row)
  if (!demoMode) {
    busy.value = true
    try {
      const response = await postData('/hub/disinfection-certificates/' + row.certificateId + '/reprint', {})
      printedDetails.value = response.printPayload
      await nextTick()
      window.print()
    } catch (error) {
      showToast(apiMessage(error, '재출력 정보를 불러오지 못했습니다. 다시 시도해 주세요.'), 'error');
    } finally {
      busy.value = false
    }
    return
  }
  await nextTick()
  window.print()
}

const dateText = (date) => date.replaceAll('-', '.')
const issuedText = (row) => dateText(row.date) + ' ' + row.time

// 선택한 방문의 자료를 공통 필증 표로 넘깁니다. 미완료 차량은 소독일시를 표시하지 않습니다.
const certificateDetails = computed(() => {
  const row = selected.value
  if (!row) return null
  if (!demoMode) {
    const info = printedDetails.value ?? detail.data.value
    if (!info) return { plate: row.plate, purpose: row.purpose, completion: row.completed ? '완료' : '미완료' }
    return {
      plate: info.plateNumber, purpose: row.purpose, facility: info.facilityName,
      name: info.maskedDriverName, phone: info.maskedDriverPhone,
      route: [info.routeFrom, info.routeTo].filter(Boolean).join(' → '),
      date: displayDateTime(info.disinfectedAt), region: info.region, treatment: info.disinfectionNote,
      completion: '완료',
    }
  }
  return {
    plate: row.plate,
    purpose: row.purpose,
    facility: HUB_ISSUING_FACILITY,
    date: row.completed ? issuedText(row) : '미완료',
    completion: row.completed ? '완료' : '미완료',
    name: row.driverName,
    phone: row.driverPhone,
    route: row.vehicleRoute,
    region: row.disinfectionRegion,
    treatment: row.completed ? row.treatment : '미완료',
  }
})

// 선택한 행만 내려받을 때는 조회된 데이터를 Excel에서 열 수 있는 CSV로 저장합니다.
function downloadCsv(rows) {
  const data = [
    ['차량번호', '차량 용도', '소독 완료 여부', '발급일시', '필증번호', '상태'],
    ...rows.map((row) => [
      row.plate,
      row.purpose,
      row.completed ? '완료' : '미완료',
      row.certificate ? issuedText(row) : '',
      row.certificate,
      row.status ?? (row.certificate ? '유효' : '미발급'),
    ]),
  ]
  const escapeCell = (value) => {
    const text = String(value ?? '')
    // 스프레드시트가 입력값을 수식으로 해석하지 않고 텍스트로 열도록 합니다.
    const escaped = /^\s*[=+\-@]/.test(text) ? "'" + text : text
    return '"' + escaped.replaceAll('"', '""') + '"'
  }
  const csv = data
    .map((row) => row.map(escapeCell).join(','))
    .join('\r\n')
  const url = URL.createObjectURL(new Blob(['\uFEFF', csv], { type: 'text/csv;charset=utf-8' }))
  const link = document.createElement('a')
  link.href = url
  link.download = '소독필증-발급-내역.csv'
  link.click()
  setTimeout(() => URL.revokeObjectURL(url), 0)
  // 파일 저장 위치는 브라우저가 결정하므로 다운로드가 시작됨을 안내합니다.
  showToast('소독필증 발급 내역을 내려받습니다.', 'info');
}

async function downloadRecords() {
  if (busy.value) return
  if (demoMode) {
    const checked = results.value.filter((row) => checkedRows.has(row.id))
    return downloadCsv(checked.length ? checked : results.value)
  }
  if (checkedRows.size) return downloadCsv([...checkedRows.values()])
  busy.value = true
  try {
    const file = await api.get('/hub/disinfection-certificates/export', { params: serverFilters(), responseType: 'blob' })
    const url = URL.createObjectURL(file)
    const link = document.createElement('a')
    link.href = url
    link.download = '소독필증-발급-내역.xlsx'
    link.click()
    setTimeout(() => URL.revokeObjectURL(url), 0)
    showToast('소독필증 발급 내역을 내려받습니다.', 'info');
  } catch (error) {
    showToast(apiMessage(error, '발급 내역을 내려받지 못했습니다. 다시 시도해 주세요.'), 'error');
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="vehicle-register hub-issue">
    <p class="overview-intro">
      거점소독시설에서 소독을 완료한 축산관계차량의 소독필증을 발급하고, 발급 이력을 관리합니다.
    </p>

    <!-- 전국 관리자 화면과 같은 카드 스타일을 사용하되 거점의 발급·소독 수치를 표시합니다. -->
    <div class="vehicle-register__summary" aria-label="거점 소독필증 발급 집계">
      <article
        v-for="item in kpis"
        :key="item.title"
        class="vehicle-register__card"
        :class="{ 'vehicle-register__summary--alert': item.alert }"
      >
        <span class="vehicle-register__mark"><component :is="item.icon" aria-hidden="true" /></span>
        <div>
          <h2>{{ item.title }}</h2>
          <p>
            <strong>{{ item.value == null ? '—' : fmt.format(item.value) }}</strong> {{ item.unit }}
          </p>
          <p v-if="item.deltaText" class="hub-issue__delta" :class="'hub-issue__delta--' + item.deltaTone">
            {{ item.deltaText }}
          </p>
        </div>
      </article>
    </div>

    <!-- 미발급 방문은 발급일이 없으므로 소독일을 기준으로 같은 기간 안에서 찾습니다. -->
    <form
      class="vehicle-register__card vehicle-register__filters hub-issue__filters"
      @submit.prevent="search"
    >
      <h2><Search aria-hidden="true" />조회 조건</h2>
      <div class="hub-issue__dates" role="group" aria-label="발급일 (미발급은 소독일 기준)">
        <span>발급일</span><input v-model="draft.from" type="date" aria-label="발급일 시작" />
        <span aria-hidden="true">~</span
        ><input v-model="draft.to" type="date" aria-label="발급일 종료" />
      </div>
      <label
        >소독 완료 여부
        <select v-model="draft.completed">
          <option value="">전체</option>
          <option value="yes">완료</option>
          <option value="no">미완료</option>
        </select>
      </label>
      <label
        >차량번호<input
          v-model.trim="draft.plate"
          type="search"
          placeholder="차량번호를 입력하세요."
      /></label>
      <button class="vehicle-register__submit hub-issue__submit" type="submit">
        조회
      </button>
      <button class="hub-issue__reset" type="button" @click="resetFilters">초기화</button>
      <!-- 기간 입력 오류는 검색 영역에서 수정할 수 있도록 안내합니다. -->
      <InlineFeedback class="vehicle-register__notice" :message="rangeError" />
    </form>
    <ApiQueryStatus :pending="busy && !confirmVisit" label="소독필증 작업 처리 중" />
    <ApiQueryStatus :pending="listing.pending.value" :error="listing.error.value" @retry="listing.retry" />
    <AppConfirmDialog
      v-if="!demoMode"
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

    <div class="hub-issue__body">
      <section
        class="vehicle-register__card vehicle-register__results hub-issue__list"
        aria-labelledby="hub-issue-list"
      >
        <header class="vehicle-register__results-header">
          <h2 id="hub-issue-list"><List aria-hidden="true" />소독필증 발급 내역</h2>
          <div class="hub-issue__toolbar">
            <button type="button" @click="refresh"><RotateCcw aria-hidden="true" />새로고침</button>
            <button
              type="button"
              :disabled="busy || (demoMode ? !results.length : !checkedRows.size && !listing.data.value?.pageInfo.totalElements)"
              @click="downloadRecords"
            >
              <Download aria-hidden="true" />엑셀 다운로드
            </button>
          </div>
        </header>
        <div class="vehicle-register__table hub-issue__table">
          <AppDataTable
            :data="pageRows"
            row-key="id"
            :current-row-key="selected?.id ?? ''"
            aria-label="거점 소독필증 발급 내역"
            empty-text="조회 조건에 맞는 소독필증 내역이 없습니다."
            :row-class-name="({ row }) => (selected?.id === row.id ? 'hub-issue__record hub-issue__selected' : 'hub-issue__record')"
            clickable
            @row-click="selectItem"
          >
            <ElTableColumn width="44">
              <template #header>
                <input
                  type="checkbox"
                  aria-label="현재 페이지 전체 선택"
                  :checked="pageRows.length > 0 && selectedOnPage === pageRows.length"
                  :indeterminate.prop="selectedOnPage > 0 && selectedOnPage < pageRows.length"
                  :disabled="!pageRows.length"
                  @change="togglePageChecks($event.target.checked)"
                />
              </template>
              <template #default="{ row }">
                <input
                  type="checkbox"
                  :aria-label="row.plate + ' 선택'"
                  :checked="checkedRows.has(row.id)"
                  @click.stop
                  @change="toggleChecked(row, $event.target.checked)"
                />
              </template>
            </ElTableColumn>
            <ElTableColumn label="번호" width="56">
              <template #default="{ $index }">{{ (page - 1) * PAGE_SIZE + $index + 1 }}</template>
            </ElTableColumn>
            <ElTableColumn label="차량번호" min-width="105">
              <template #default="{ row }">
                <span class="app-data-table__primary">{{ row.plate }}</span>
              </template>
            </ElTableColumn>
            <ElTableColumn prop="purpose" label="차량 용도" min-width="105" />
            <ElTableColumn label="소독 완료 여부" width="110">
              <template #default="{ row }">
                <span
                  class="vehicle-register__badge"
                  :class="{ 'vehicle-register__badge--pending': !row.completed }"
                  >{{ row.completed ? '완료' : '미완료' }}</span
                >
              </template>
            </ElTableColumn>
            <ElTableColumn label="발급일시" min-width="135">
              <template #default="{ row }">{{ row.certificate ? issuedText(row) : '–' }}</template>
            </ElTableColumn>
            <ElTableColumn label="필증 번호" min-width="145">
              <template #default="{ row }">
                <span class="hub-issue__cert-no" :title="row.certificate || undefined">{{ row.certificate || '–' }}</span>
              </template>
            </ElTableColumn>
            <ElTableColumn label="상태" width="82">
              <template #default="{ row }">
                <span
                  class="vehicle-register__badge"
                  :class="{ 'vehicle-register__badge--pending': !row.certificate }"
                  >{{ row.status ?? (row.certificate ? '유효' : '미발급') }}</span
                >
              </template>
            </ElTableColumn>
            <ElTableColumn label="관리" width="128">
              <template #default="{ row }">
                <div class="hub-issue__row-actions">
                  <button
                    type="button"
                    class="hub-issue__primary"
                    :aria-label="row.plate + ' 발급'"
                    :disabled="demoMode ? !row.completed : busy || Boolean(row.certificate)"
                    @click.stop="issue(row)"
                  >
                    발급
                  </button>
                  <button
                    type="button"
                    class="hub-issue__secondary"
                    :aria-label="row.plate + ' 재출력'"
                    :disabled="!row.certificate || busy"
                    @click.stop="reprint(row)"
                  >
                    재출력
                  </button>
                </div>
              </template>
            </ElTableColumn>
          </AppDataTable>
        </div>
        <AppPagination
          :current-page="page"
          :page-count="totalPages"
          :disabled="listing.pending.value"
          label="발급 내역 페이지"
          @change="changePage"
        />
      </section>

      <section
        class="vehicle-register__card hub-issue__preview"
        aria-labelledby="hub-issue-preview"
      >
        <header class="gps-panel__header">
          <h2 id="hub-issue-preview"><FileText aria-hidden="true" />소독필증 미리보기</h2>
          <span
            v-if="selected"
            class="vehicle-register__badge"
            :class="{ 'vehicle-register__badge--pending': !selected.certificate }"
            >{{ selected.status ?? (selected.certificate ? '유효' : '미발급') }}</span
          >
        </header>
        <ApiQueryStatus :pending="detail.pending.value" :error="detail.error.value" @retry="detail.retry" />
        <template v-if="selected">
          <!-- 화면 미리보기와 인쇄가 같은 문서를 사용하므로 내용 차이가 생기지 않습니다. -->
          <DisinfectionCertificate
            class="hub-issue__paper"
            heading-tag="h3"
            :serial="selected.certificate || '미발급'"
            :details="certificateDetails"
            :notice="selected.certificate ? undefined : selected.completed
              ? '발급 전 미리보기입니다.'
              : '이 차량은 소독 완료 확인이 필요합니다.'"
          />
          <div class="hub-issue__preview-actions">
            <button
              class="hub-issue__primary"
              type="button"
              :disabled="demoMode ? !selected.completed : busy || Boolean(selected.certificate)"
              @click="issue(selected)"
            >
              소독필증 발급
            </button>
            <button
              class="hub-issue__secondary"
              type="button"
              :disabled="!selected.certificate || busy"
              @click="reprint(selected)"
            >
              재출력
            </button>
          </div>
        </template>
        <p v-else class="hub-issue__empty">미리 볼 차량이 없습니다.</p>
      </section>
    </div>
  </div>
</template>
