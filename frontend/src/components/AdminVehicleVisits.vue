<!-- 관리자/거점소독시설 관리자의 차량 출입 이력조회 화면 -->

<script setup>
import { computed, nextTick, reactive, ref, watch } from 'vue'
import {
  ChevronsUpDown,
  Eye,
  EyeOff,
  FileCheck2,
  FileText,
  Layers,
  List,
  TriangleAlert,
  Truck,
} from 'lucide-vue-next'
import { ElTableColumn } from 'element-plus'
import { ADMIN_VEHICLE_VISITS, ADMIN_VISIT_SUMMARY } from '../api/adminVehicleVisitDemo.js'
import { loadDemoPlateCorrection } from '../api/hubPlateDemo.js'
import { createHubDemoCertificateRows } from '../api/hubCertificateIssueDemo.js'
import { PROVINCES, regionSearchNames } from '../constants/koreanDistricts.js'
import { isDemoMode } from '../api/client.js'
import {
  displayDateTime, displayDisinfectionRegion, facilityLabel, kstDateTime,
  loadCertificatePersonalInformation, loadVisitCertificate, loadVisits, vehicleTypes,
} from '../api/operations.js'
import { useApiQuery } from '../composables/useApiQuery.js'
import ApiQueryStatus from './ApiQueryStatus.vue'
import AppDataTable from './AppDataTable.vue'
import AppPagination from './AppPagination.vue'
import DisinfectionCertificate from './DisinfectionCertificate.vue'
import InlineFeedback from './InlineFeedback.vue';

// 두 역할이 검색과 목록을 공유하고, 통합 관리자에게만 전국 집계 카드를 표시합니다.
const props = defineProps({ showSummary: { type: Boolean, default: true } })
const demoMode = isDemoMode()

const PAGE_SIZE = 10
const icons = { truck: Truck, check: FileCheck2, alert: TriangleAlert, total: Layers }
const defaults = {
  from: '',
  to: '',
  facilityType: '',
  region: '',
  facility: '',
  plate: '',
  status: '',
}
const regions = PROVINCES
const facilityTypes = ['거점소독시설', '통제초소']

// draft에는 입력 중인 값, filters에는 마지막으로 조회 버튼을 눌렀을 때의 조건을 보관합니다.
const draft = reactive({ ...defaults })
const filters = ref({ ...defaults })
const page = ref(1)
const newestFirst = ref(true)
const error = ref('')
const selectedVisitId = ref(null)
const previewHeading = ref(null)

// 시연에서는 거점 발급 화면의 합성 필증을 연결한 출입 건에만 사용합니다.
const demoCertificates = demoMode
  ? new Map(createHubDemoCertificateRows().map((row) => [row.id, row]))
  : null
const checkedCertificateStates = reactive(new Map())

// 거점은 이전 필증의 유효 여부와 관계없이 이번 방문의 완료 기록을 따릅니다.
function isDisinfectionConfirmed(status, fallback, facilityType) {
  if (facilityType === '거점소독시설') return fallback
  if (status === 'VALID') return true
  if (status === 'EXPIRED' || status === 'USED') return false
  return fallback
}

// 두 화면은 같은 검색 조건을 사용하며, 시설 관리자의 조회 범위는 서버에서 제한합니다.
const listing = useApiQuery(() => {
  if (demoMode) return null
  const { from, to, facilityType, region, facility, plate, status } = filters.value
  const params = {
    page: page.value - 1, size: PAGE_SIZE, plateNumber: plate,
    from: from && from + ':00+09:00', to: to && to + ':59.999999+09:00',
    disinfectionStatus: status.toUpperCase(),
    sort: newestFirst.value ? 'enteredAt,desc' : 'enteredAt,asc',
  }
  Object.assign(params, { region: regionSearchNames(region), facilityName: facility,
    facilityType: ({ 거점소독시설: 'DISINFECTION_HUB', 통제초소: 'CHECKPOINT' })[facilityType] })
  return params
}, (params, signal) => loadVisits(!props.showSummary, params, signal))
watch(listing.data, (data) => {
  checkedCertificateStates.clear()
  // 조회 기준 변경으로 마지막 페이지가 사라지면 서버의 현재 마지막 페이지를 다시 요청합니다.
  if (data && page.value > Math.max(1, data.pageInfo.totalPages)) {
    page.value = Math.max(1, data.pageInfo.totalPages)
  }
})
const summary = computed(() => {
  if (demoMode) return ADMIN_VISIT_SUMMARY
  const data = listing.data.value?.summary
  // 로딩 중에도 상단 출입 현황 카드 영역을 유지해 본문이 아래로 밀리지 않게 합니다.
  if (!data) return ADMIN_VISIT_SUMMARY.map((card) => ({ ...card, count: '—', change: '' }))
  const counts = [data.todayCount, data.confirmedCount, data.unconfirmedCount, data.cumulativeCount]
  const changes = [data.todayDiff, data.confirmedDiff, data.unconfirmedDiff]
  return ADMIN_VISIT_SUMMARY.map((card, index) => ({
    ...card, count: counts[index].toLocaleString('ko-KR'),
    change: changes[index] === undefined ? '' : '전일 대비 ' + (changes[index] > 0 ? '+' : '') + changes[index] + '건',
  }))
})

const normalizePlate = (value) => value.replace(/\s/g, '')
const formatTime = (value) => value.replaceAll('-', '.').replace('T', ' ')

// 입력한 종료 시각의 분 전체를 포함하기 위해 초를 자르고 비교합니다.
const results = computed(() => {
  const { from, to, facilityType, region, facility, plate, status } = filters.value
  return ADMIN_VEHICLE_VISITS.map((visit) => ({
    ...visit,
    // 대표 시연 인식과 연결된 방문만 저장된 교정 번호로 읽습니다.
    plate: visit.certificateId === 'hub-visit-284' ? loadDemoPlateCorrection() || visit.plate : visit.plate,
    confirmed: isDisinfectionConfirmed(demoCertificates?.get(visit.certificateId)?.status, visit.confirmed),
  })).filter((visit) => {
    const minute = visit.time.slice(0, 16)
    return (
      (!from || minute >= from) &&
      (!to || minute <= to) &&
      (!facilityType || visit.facilityType === facilityType) &&
      (!region || visit.region === region) &&
      (!facility || visit.facility.includes(facility)) &&
      (!plate || normalizePlate(visit.plate).includes(normalizePlate(plate))) &&
      (!status || visit.confirmed === (status === 'confirmed'))
    )
  }).sort((left, right) =>
    newestFirst.value ? right.time.localeCompare(left.time) : left.time.localeCompare(right.time),
  )
})

const resultCount = computed(() => demoMode ? results.value.length : listing.data.value?.pageInfo.totalElements ?? 0)
const totalPages = computed(() => Math.max(1, demoMode ? Math.ceil(resultCount.value / PAGE_SIZE) : listing.data.value?.pageInfo.totalPages ?? 1))
const pageRows = computed(() =>
  demoMode ? results.value.slice((page.value - 1) * PAGE_SIZE, page.value * PAGE_SIZE) :
    listing.data.value?.items.map((item) => ({
      id: item.entryId, time: kstDateTime(item.enteredAt), plate: item.plateNumber ?? '—',
      vehicleType: vehicleTypes[item.vehicleType] ?? item.vehicleType ?? '—', facility: item.facilityName,
      facilityType: facilityLabel(item.facilityType),
      confirmed: isDisinfectionConfirmed(
        checkedCertificateStates.get(item.certificateId), item.disinfectionStatus === 'CONFIRMED', facilityLabel(item.facilityType),
      ),
      certificateId: item.certificateId,
    })) ?? [],
)

// 목록이 있으면 선택한 행이 없거나 목록이 바뀔 때 맨 위 출입 건을 자동 선택합니다.
const selectedVisit = computed(
  () => pageRows.value.find((row) => row.id === selectedVisitId.value) ?? pageRows.value[0] ?? null,
)

// 출입 목록의 필증 ID로 조회합니다. 선택이 바뀌면 이전 조회는 취소됩니다.
const certificate = useApiQuery(
  () => !demoMode && selectedVisit.value?.certificateId,
  (id, signal) => loadVisitCertificate(!props.showSummary, id, signal),
)
const revealId = ref(null)
const personalInformation = useApiQuery(
  () => props.showSummary && !demoMode && revealId.value,
  loadCertificatePersonalInformation,
)
watch(selectedVisit, () => { revealId.value = null }, { flush: 'sync' })
const revealed = computed(() => props.showSummary && revealId.value != null &&
  revealId.value === selectedVisit.value?.certificateId && (demoMode || Boolean(personalInformation.data.value)))
const personalInformationAction = computed(() => revealId.value != null ? '개인정보 다시 가리기' : '개인정보 마스킹 해제')
function togglePersonalInformation() {
  revealId.value = revealId.value == null ? selectedVisit.value?.certificateId : null
}
// 목록을 연 뒤 유효기간이 지나도 상세에서 확인한 최신 상태를 목록과 함께 갱신합니다.
watch(certificate.data, (info) => {
  const id = selectedVisit.value?.certificateId
  if (id != null && info?.status) checkedCertificateStates.set(id, info.status)
})
// 두 관리자 미리보기의 안내는 상세 응답으로 갱신된 소독 상태까지 목록과 동일하게 반영합니다.
const unconfirmedPreview = computed(() =>
  !isDisinfectionConfirmed(
    certificate.data.value?.status, selectedVisit.value?.confirmed, selectedVisit.value?.facilityType,
  ))
const preview = computed(() => {
  if (demoMode) {
    const sample = demoCertificates.get(selectedVisit.value?.certificateId)
    if (!sample?.certificate) return null
    return {
      number: sample.certificate,
      details: {
        name: revealed.value ? sample.driverName : sample.driverName.replace(/(?<=.).(?=.)/gu, '*'),
        phone: revealed.value ? sample.driverPhone : sample.driverPhone.replace(/-\d{4}-/u, '-****-'), plate: sample.plate,
        purpose: sample.purpose, route: sample.vehicleRoute, region: sample.disinfectionRegion,
        facility: sample.facility, treatment: sample.treatment,
        date: `${sample.date.replaceAll('-', '.')} ${sample.time}`, completion: '완료',
      },
    }
  }
  const info = certificate.data.value
  if (!info) return null
  return {
    number: info.certificateNo,
    details: {
      name: revealed.value ? personalInformation.data.value.driverName : info.maskedDriverName,
      phone: revealed.value ? personalInformation.data.value.driverPhone : info.maskedDriverPhone,
      plate: info.plateNumber,
      purpose: vehicleTypes[info.vehicleType] ?? info.vehicleType,
      route: [info.routeFrom, info.routeTo].filter(Boolean).join(' → '),
      region: displayDisinfectionRegion(info), facility: info.facilityName, treatment: info.disinfectionNote,
      date: displayDateTime(info.disinfectedAt), completion: '완료',
    },
  }
})
const certificateNotice = computed(() => {
  if (!demoMode && selectedVisit.value?.facilityType === '거점소독시설') {
    return unconfirmedPreview.value ? '이번 방문의 소독 완료 기록이 없습니다.' : undefined
  }
  if (certificate.data.value?.status === 'USED') return '사용 완료된 소독필증입니다.'
  return unconfirmedPreview.value ? '위 차량의 소독 상태를 확인이 필요합니다.' : undefined
})

// 다른 행을 선택하면 미리보기만 바꾸며, 같은 행을 다시 눌러도 선택을 해제하지 않습니다.
async function openPreview(row) {
  if (selectedVisit.value?.id === row.id) return
  selectedVisitId.value = row.id
  await nextTick()
  previewHeading.value?.focus({ preventScroll: true })
}

// 페이지, 정렬, 조회 조건을 바꾸면 새 목록의 첫 행이 자동 선택되도록 수동 선택을 비웁니다.
watch([page, newestFirst, filters], () => { selectedVisitId.value = null })

function search() {
  if (draft.from && draft.to && draft.from > draft.to) {
    error.value = '출입 시작 일시는 종료 일시보다 늦을 수 없습니다.'
    return
  }
  error.value = ''
  filters.value = { ...draft }
  page.value = 1
}

// 초기화는 입력값과 조회 결과를 동시에 최초 상태로 되돌립니다.
function reset() {
  Object.assign(draft, defaults)
  newestFirst.value = true
  search()
}

function toggleSort() {
  newestFirst.value = !newestFirst.value
  page.value = 1
}
</script>

<template>
  <div class="vehicle-register vehicle-register--fill-results vehicle-visits">
    <p class="overview-intro">축산관계차량의 시설별 출입 기록 및 소독 이력을 확인합니다.</p>
    <ApiQueryStatus :pending="listing.pending.value" :error="listing.error.value" @retry="listing.retry" />

    <!-- 상단은 시안의 전체 집계 예시이며, 목록 위의 건수는 현재 검색된 시연 기록 수입니다. -->
    <div v-if="showSummary" class="vehicle-register__summary" aria-label="차량 출입 현황">
      <article
        v-for="card in summary"
        :key="card.label"
        class="vehicle-register__card"
        :class="{ 'vehicle-register__summary--alert': card.icon === 'alert' }"
      >
        <span class="vehicle-register__mark"
          ><component :is="icons[card.icon]" aria-hidden="true"
        /></span>
        <div>
          <h2>{{ card.label }}</h2>
          <p>
            <strong>{{ card.count }}</strong> 건
          </p>
          <p v-if="card.change" class="vehicle-visits__change">▲ {{ card.change }}</p>
        </div>
      </article>
    </div>

    <!-- 기본 입력과 선택 상자를 사용해 키보드에서도 검색 조건을 설정할 수 있습니다. -->
    <form
      class="vehicle-register__card vehicle-register__filters vehicle-visits__filters"
      @submit.prevent="search"
    >
      <div class="vehicle-visits__range" role="group" aria-label="출입 기간">
        <span>출입 기간</span>
        <input v-model="draft.from" type="datetime-local" aria-label="출입 시작 일시" />
        <span aria-hidden="true">~</span>
        <input v-model="draft.to" type="datetime-local" aria-label="출입 종료 일시" />
      </div>
      <label
        >시설 유형
        <select v-model="draft.facilityType">
          <option value="">전체</option>
          <option v-for="type in facilityTypes" :key="type">{{ type }}</option>
        </select>
      </label>
      <label
        >지역
        <select v-model="draft.region">
          <option value="">전체 지역</option>
          <option v-for="region in regions" :key="region">{{ region }}</option>
        </select>
      </label>
      <label
        >시설명
        <input v-model.trim="draft.facility" type="search" placeholder="시설명을 입력하세요." />
      </label>
      <label
        >차량번호
        <input
          v-model.trim="draft.plate"
          type="search"
          placeholder="차량번호를 입력하세요. (예: 83다9012)"
        />
      </label>
      <label
        >소독 상태
        <select v-model="draft.status">
          <option value="">전체</option>
          <option value="confirmed">확인</option>
          <option value="unconfirmed">미확인</option>
        </select>
      </label>
      <div class="vehicle-visits__actions">
        <button class="vehicle-register__submit" type="submit">
          조회
        </button>
        <button class="vehicle-visits__reset" type="button" @click="reset">
          초기화
        </button>
      </div>
      <!-- 잘못된 출입 기간은 기간 입력을 고칠 수 있도록 필터 안에서 안내합니다. -->
      <InlineFeedback class="vehicle-register__notice" :message="error" />
    </form>

    <!-- 차량 등록 정보 조회와 같은 그리드를 사용해 목록과 미리보기를 나란히 배치합니다. -->
    <div class="vehicle-register__body" :class="{ 'vehicle-register__body--expanded': selectedVisit }">
      <section
        class="vehicle-register__card vehicle-register__results"
        aria-labelledby="vehicle-visits-title"
      >
        <header class="vehicle-register__results-header">
          <h2 id="vehicle-visits-title">
            <List aria-hidden="true" /> 출입 이력 목록
            <span aria-live="polite">총 {{ resultCount.toLocaleString('ko-KR') }}건</span>
          </h2>
        </header>
        <div class="app-grid-body vehicle-register__table vehicle-visits__table">
          <AppDataTable
            :data="pageRows"
            row-key="id"
            :current-row-key="selectedVisit?.id ?? ''"
            aria-label="차량 출입 이력 목록"
            aria-description="행을 선택하면 소독필증 미리보기가 열립니다."
            empty-text="조회 조건에 맞는 출입 이력이 없습니다."
            height="100%"
            clickable
            @row-click="openPreview"
          >
            <!-- 모든 열에 최소 너비를 지정해 여유 공간을 함께 나누고, 좁아지면 필요한 너비를 유지합니다. -->
            <ElTableColumn label="번호" min-width="68">
              <template #default="{ $index }">{{ (page - 1) * PAGE_SIZE + $index + 1 }}</template>
            </ElTableColumn>
            <ElTableColumn min-width="160">
              <template #header>
                <button
                  class="vehicle-visits__sort"
                  type="button"
                  :aria-label="newestFirst ? '출입 일시 내림차순 정렬' : '출입 일시 오름차순 정렬'"
                  @click="toggleSort"
                >
                  출입 일시 <ChevronsUpDown aria-hidden="true" />
                </button>
              </template>
              <template #default="{ row }">{{ formatTime(row.time) }}</template>
            </ElTableColumn>
            <ElTableColumn prop="plate" label="차량번호" min-width="115" />
            <!-- 두 관리자 역할이 공유하는 출입 목록에 같은 머리글을 사용합니다. -->
            <ElTableColumn prop="vehicleType" label="차량 용도" min-width="115" />
            <ElTableColumn prop="facility" label="시설명" min-width="165" />
            <ElTableColumn label="시설 유형" min-width="120">
              <template #default="{ row }">
                <span
                  class="vehicle-register__badge"
                  :class="{ 'vehicle-visits__badge--blue': row.facilityType === '통제초소' }"
                  >{{ row.facilityType }}</span
                >
              </template>
            </ElTableColumn>
            <!-- 소독 상태는 색상과 글자로 구분합니다. -->
            <ElTableColumn label="소독 상태" min-width="110">
              <template #default="{ row }">
                <span
                  class="vehicle-register__badge vehicle-visits__status"
                  :class="{ 'vehicle-register__badge--danger': !row.confirmed }"
                >
                  {{ row.confirmed ? '확인' : '미확인' }}
                </span>
              </template>
            </ElTableColumn>
          </AppDataTable>
        </div>
        <AppPagination
          v-model:current-page="page"
          :page-count="totalPages"
          :disabled="listing.pending.value"
          label="출입 이력 페이지"
        />
      </section>

      <section
        v-if="selectedVisit"
        class="vehicle-register__card vehicle-register__detail"
        aria-labelledby="vehicle-visits-preview-title"
      >
        <header class="vehicle-register__results-header">
          <div class="vehicle-visits__preview-heading">
            <h2 id="vehicle-visits-preview-title" ref="previewHeading" tabindex="-1">
              <FileText aria-hidden="true" /> 소독필증 미리보기
            </h2>
          </div>
          <!-- 통합 관리자 미리보기에서만 개인정보 마스킹 해제 토글 버튼을 표시합니다. -->
          <div v-if="showSummary && preview && !certificate.pending.value && !certificate.error.value" class="flex shrink-0 items-center gap-2">
            <button
              type="button"
              :aria-label="personalInformationAction"
              :title="personalInformationAction"
              :aria-pressed="revealed"
              @click="togglePersonalInformation"
            >
              <component :is="revealed ? EyeOff : Eye" aria-hidden="true" />
            </button>
          </div>
        </header>
        <!-- 필증 내용만 스크롤할 수 있도록 제목과 닫기 버튼에서 분리합니다. -->
        <div class="vehicle-visits__preview-content">
          <p v-if="certificate.pending.value" role="status">소독필증을 불러오는 중입니다.</p>
          <ApiQueryStatus v-else-if="certificate.error.value" :error="certificate.error.value" @retry="certificate.retry" />
          <template v-else-if="preview">
            <ApiQueryStatus v-if="revealId != null" :pending="personalInformation.pending.value"
              :error="personalInformation.error.value" @retry="personalInformation.retry" />
            <DisinfectionCertificate
              :serial="preview.number"
              :details="preview.details"
              heading-tag="h3"
              :notice="certificateNotice"
              :notice-warning="unconfirmedPreview"
            />
          </template>
          <p v-else>{{ selectedVisit?.plate }} 출입 건에 연결된 소독필증이 없습니다.</p>
        </div>
      </section>
    </div>
  </div>
</template>
