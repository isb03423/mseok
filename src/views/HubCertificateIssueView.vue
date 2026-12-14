<!-- 거점소독시설관리자의 소독필증 발급조회 화면 -->

<script setup>
import { computed, nextTick, reactive, ref } from 'vue'
import {
  ChevronLeft,
  ChevronRight,
  CircleCheck,
  ClipboardCheck,
  Clock3,
  Download,
  FileText,
  List,
  RotateCcw,
  Search,
} from 'lucide-vue-next'
import DisinfectionCertificate from '../components/DisinfectionCertificate.vue'
import {
  createHubDemoCertificateRows,
  demoCertificateExpiryDate,
  demoCertificateNumber,
  HUB_CERTIFICATE_TOTALS,
  HUB_ISSUING_FACILITY,
} from '../api/hubCertificateIssueDemo.js'

const PAGE_SIZE = 10
const defaults = { from: '2026-12-10', to: '2026-12-10', completed: '', plate: '' }
const draft = reactive({ ...defaults })
const filters = ref({ ...defaults })
const items = ref(createHubDemoCertificateRows())
const initialIssuedCount = items.value.filter((row) => row.certificate).length
const page = ref(1)
const selectedId = ref(items.value[0].id)
const checkedIds = ref([items.value[0].id])
const rangeError = ref('')
const message = ref('')
const fmt = new Intl.NumberFormat('ko-KR')

// 발급할 때는 시연 목록만 바꿉니다. 위 집계는 시안 수치에 이번 화면에서 새로 발급한 건을 더해 표시합니다.
const issuedCount = computed(
  () => items.value.filter((row) => row.certificate).length - initialIssuedCount,
)
const kpis = computed(() => [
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
const totalPages = computed(() => Math.max(1, Math.ceil(results.value.length / PAGE_SIZE)))
const pageRows = computed(() =>
  results.value.slice((page.value - 1) * PAGE_SIZE, page.value * PAGE_SIZE),
)
const selected = computed(
  () => pageRows.value.find((row) => row.id === selectedId.value) ?? pageRows.value[0],
)
const selectedOnPage = computed(
  () => pageRows.value.filter((row) => checkedIds.value.includes(row.id)).length,
)

function search() {
  if (draft.from && draft.to && draft.from > draft.to) {
    rangeError.value = '발급 시작일은 종료일보다 늦을 수 없습니다.'
    return
  }
  rangeError.value = ''
  message.value = ''
  filters.value = { ...draft }
  changePage(1)
}

function changePage(nextPage) {
  page.value = nextPage
  selectedId.value = ''
}

function refresh() {
  // 재조회는 현재 조건을 적용합니다. 이미 시연으로 발급한 기록은 화면을 떠날 때까지 남습니다.
  search()
  if (!rangeError.value) message.value = '발급 내역을 다시 조회했습니다.'
}

function selectItem(row) {
  selectedId.value = row.id
  message.value = ''
}

function toggleChecked(row, checked) {
  checkedIds.value = checked
    ? [...checkedIds.value, row.id]
    : checkedIds.value.filter((id) => id !== row.id)
  if (checked) selectItem(row)
}

function togglePageChecks(checked) {
  const ids = pageRows.value.map((row) => row.id)
  const otherPages = checkedIds.value.filter((id) => !ids.includes(id))
  checkedIds.value = checked ? [...otherPages, ...ids] : otherPages
}

// 이미 발급된 건은 같은 필증번호를 유지합니다. 미완료 기록에는 버튼을 비활성화합니다.
function issue(row) {
  if (!row.completed) return
  selectItem(row)
  if (row.certificate) {
    message.value = '이미 발급된 소독필증입니다. 재출력할 수 있습니다.'
    return
  }
  row.certificate = demoCertificateNumber(row)
  message.value = '시연용 소독필증을 발급했습니다.'
}

async function reprint(row) {
  if (!row.certificate) return
  selectItem(row)
  await nextTick()
  window.print()
}

const dateText = (date) => date.replaceAll('-', '.')
const issuedText = (row) => dateText(row.date) + ' ' + row.time

function expiresText(row) {
  return dateText(demoCertificateExpiryDate(row.date)) + ' ' + row.time
}

// 선택한 방문의 자료를 공통 필증 표로 넘깁니다. 미완료 차량은 소독일시를 표시하지 않습니다.
const certificateDetails = computed(() => {
  const row = selected.value
  if (!row) return null
  return {
    plate: row.plate,
    purpose: row.purpose,
    facility: HUB_ISSUING_FACILITY,
    date: row.completed ? issuedText(row) : '미완료',
    completion: row.completed ? '완료' : '미완료',
    validity: row.certificate ? issuedText(row) + ' ~ ' + expiresText(row) + ' (7일)' : '발급 후 7일',
    name: row.driverName,
    phone: row.driverPhone,
    route: row.vehicleRoute,
    region: row.disinfectionRegion,
    treatment: row.completed ? row.treatment : '미완료',
  }
})

// 체크한 결과만 내보냅니다. 체크가 없으면 검색 결과 전체를 CSV로 저장해 Excel에서 열 수 있게 합니다.
function downloadCsv() {
  const checked = results.value.filter((row) => checkedIds.value.includes(row.id))
  const rows = checked.length ? checked : results.value
  const data = [
    ['차량번호', '차량 용도', '소독 완료 여부', '발급일시', '필증번호', '상태'],
    ...rows.map((row) => [
      row.plate,
      row.purpose,
      row.completed ? '완료' : '미완료',
      row.certificate ? issuedText(row) : '',
      row.certificate,
      row.certificate ? '유효' : '미발급',
    ]),
  ]
  const csv = data
    .map((row) => row.map((value) => '"' + value.replaceAll('"', '""') + '"').join(','))
    .join('\r\n')
  const url = URL.createObjectURL(new Blob(['\uFEFF', csv], { type: 'text/csv;charset=utf-8' }))
  const link = document.createElement('a')
  link.href = url
  link.download = '소독필증-발급-내역.csv'
  link.click()
  setTimeout(() => URL.revokeObjectURL(url), 0)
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
            <strong>{{ fmt.format(item.value) }}</strong> {{ item.unit }}
          </p>
          <p v-if="item.delta" class="hub-issue__delta">▲ 전일 대비 {{ item.delta }}</p>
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
      <p v-if="rangeError" class="vehicle-register__notice" role="alert">{{ rangeError }}</p>
    </form>
    <p v-if="message" class="hub-issue__message" role="status">{{ message }}</p>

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
              :disabled="!results.length"
              title="Excel에서 열 수 있는 CSV 파일"
              @click="downloadCsv"
            >
              <Download aria-hidden="true" />엑셀 다운로드
            </button>
          </div>
        </header>
        <!-- 머리글과 한 페이지의 최대 행 수를 기준으로 행 높이를 정합니다. -->
        <div
          class="vehicle-register__table hub-issue__table"
          :style="{ '--hub-issue-table-rows': PAGE_SIZE + 1 }"
        >
          <table aria-label="거점 소독필증 발급 내역">
            <thead>
              <tr>
                <th scope="col">
                  <input
                    type="checkbox"
                    aria-label="현재 페이지 전체 선택"
                    :checked="pageRows.length > 0 && selectedOnPage === pageRows.length"
                    :indeterminate.prop="selectedOnPage > 0 && selectedOnPage < pageRows.length"
                    :disabled="!pageRows.length"
                    @change="togglePageChecks($event.target.checked)"
                  />
                </th>
                <th scope="col">번호</th>
                <th scope="col">차량번호</th>
                <th scope="col">차량 용도</th>
                <th scope="col">소독 완료 여부</th>
                <th scope="col">발급일시</th>
                <th scope="col">필증 번호</th>
                <th scope="col">상태</th>
                <th scope="col">관리</th>
              </tr>
            </thead>
            <tbody>
              <!-- 행을 클릭하거나 키보드로 차량번호 버튼을 누르면 해당 기록을 미리 봅니다. -->
              <tr
                v-for="(row, index) in pageRows"
                :key="row.id"
                class="hub-issue__record"
                :class="{ 'hub-issue__selected': selected?.id === row.id }"
                @click="selectItem(row)"
              >
                <td>
                  <input
                    type="checkbox"
                    :aria-label="row.plate + ' 선택'"
                    :checked="checkedIds.includes(row.id)"
                    @click.stop
                    @change="toggleChecked(row, $event.target.checked)"
                  />
                </td>
                <td>{{ (page - 1) * PAGE_SIZE + index + 1 }}</td>
                <th scope="row">
                  <button
                    type="button"
                    class="vehicle-register__row-button"
                    :aria-pressed="selected?.id === row.id"
                    @click.stop="selectItem(row)"
                  >
                    {{ row.plate }}
                  </button>
                </th>
                <td>{{ row.purpose }}</td>
                <td>
                  <span
                    class="vehicle-register__badge"
                    :class="{ 'vehicle-register__badge--pending': !row.completed }"
                    >{{ row.completed ? '완료' : '미완료' }}</span
                  >
                </td>
                <td>{{ row.certificate ? issuedText(row) : '–' }}</td>
                <td>{{ row.certificate || '–' }}</td>
                <td>
                  <span
                    class="vehicle-register__badge"
                    :class="{ 'vehicle-register__badge--pending': !row.certificate }"
                    >{{ row.certificate ? '유효' : '미발급' }}</span
                  >
                </td>
                <td class="hub-issue__row-actions">
                  <button
                    type="button"
                    class="hub-issue__primary"
                    :aria-label="row.plate + ' 발급'"
                    :disabled="!row.completed"
                    @click.stop="issue(row)"
                  >
                    발급
                  </button>
                  <button
                    type="button"
                    class="hub-issue__secondary"
                    :aria-label="row.plate + ' 재출력'"
                    :disabled="!row.certificate"
                    @click.stop="reprint(row)"
                  >
                    재출력
                  </button>
                </td>
              </tr>
              <tr v-if="!pageRows.length">
                <td colspan="9" class="vehicle-register__empty">
                  조회 조건에 맞는 소독필증 내역이 없습니다.
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <nav
          v-if="totalPages > 1"
          class="vehicle-register__pagination"
          aria-label="발급 내역 페이지"
        >
          <button
            type="button"
            aria-label="이전 페이지"
            :disabled="page === 1"
            @click="changePage(page - 1)"
          >
            <ChevronLeft aria-hidden="true" />
          </button>
          <button
            v-for="value in totalPages"
            :key="value"
            type="button"
            :aria-current="page === value ? 'page' : undefined"
            @click="changePage(value)"
          >
            {{ value }}
          </button>
          <button
            type="button"
            aria-label="다음 페이지"
            :disabled="page === totalPages"
            @click="changePage(page + 1)"
          >
            <ChevronRight aria-hidden="true" />
          </button>
        </nav>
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
            >{{ selected.certificate ? '유효' : '미발급' }}</span
          >
        </header>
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
              :disabled="!selected.completed"
              @click="issue(selected)"
            >
              소독필증 발급
            </button>
            <button
              class="hub-issue__secondary"
              type="button"
              :disabled="!selected.certificate"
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
