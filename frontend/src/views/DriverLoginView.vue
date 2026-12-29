<!-- 운전자 로그인 관련 화면 -->

<script setup>
import { ChevronDown } from 'lucide-vue-next';
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import AuthBrand from '../components/AuthBrand.vue';
import IdentityPanel from '../components/IdentityPanel.vue';
import DisinfectionCertificate from '../components/DisinfectionCertificate.vue';
import { createDriverDemoApi } from '../api/driverDemoApi.js';
import DriverVehicleCard from '../components/DriverVehicleCard.vue';
import AppConfirmDialog from '../components/AppConfirmDialog.vue';
import { useRoute, useRouter } from 'vue-router';
import ApiQueryStatus from '../components/ApiQueryStatus.vue';
import SessionLoading from '../components/SessionLoading.vue';
import { requestDriverIdentity, verifyDriverIdentity } from '../api/auth.js';
import { apiMessage, hasStoredSession, isDemoMode, logout, restoreSession } from '../api/client.js';
import {
    applyDriverPlans, loadDriverCertificate, loadDriverCertificates, loadDriverPlans, loadDriverVehicles,
    loadTravelFacilities, setDriverRunning, startNextDriverPlan, subscribeDriverPlans,
} from '../api/driver.js';
import { consumePortOneRedirect, portOneConfigured, startPortOne, useMockIdentity } from '../api/portone.js';
import { loadAllPages } from '../api/operations.js';
import { useApiQuery } from '../composables/useApiQuery.js';
import { useDriverGpsTracking } from '../composables/useDriverGpsTracking.js';
import { showToast } from '../utils/feedback.js';

const demoMode = isDemoMode();
const route = useRoute();
const router = useRouter();
const DEMO_SESSION_KEY = 'mseok.driver.demo-authenticated';
const SERVICE_SCREENS = ['certificate', 'history', 'vehicles'];
const TITLES = {
    home: '운전자 서비스',
    identity: '운전자 로그인',
    certificate: '내 소독필증',
    history: '발급 이력 조회',
    vehicles: '내 차량 관리',
};
const busy = ref(false);
// 서비스 화면은 인증과 차량 조회가 끝난 뒤에만 열립니다.
const restoring = ref(!demoMode && hasStoredSession('driver'));
const authenticated = ref(false);
const screen = computed(() => {
    if (!authenticated.value) return 'identity';
    const requested = route.query.screen;
    return SERVICE_SCREENS.includes(requested) ? requested : 'home';
});
const heading = ref(null);
const viewingHistoryRecord = ref(false);
const selectedVehicle = ref('');
const selectedRecord = ref('');
const month = ref('');
const api = demoMode ? createDriverDemoApi() : null;
const vehicles = ref([]);
const activeVehicle = computed(
    () => vehicles.value.find((vehicle) => vehicle.plate === selectedVehicle.value) ?? vehicles.value[0],
);
const operation = ref(null);
const isNextTrip = ref(false);
const operationBusy = ref(false);
const operationError = ref('');
const isEndingRun = computed(() => Boolean(operation.value?.running) && !isNextTrip.value);
const operationLabel = computed(() => (isEndingRun.value ? '운행 종료' : '운행 시작'));
const needsDestination = computed(() => authenticated.value && Boolean(operation.value) && !isEndingRun.value);
const destinationFacilityId = ref('');
// 확인창을 닫거나 로그아웃하면 조회 조건이 꺼지면서 진행 중인 요청도 취소됩니다.
const travelFacilities = useApiQuery(
    () => needsDestination.value,
    (_, signal) => (demoMode ? api.listTravelFacilities() : loadTravelFacilities(signal)),
);
const hasNoTravelFacilities = computed(() => {
    const data = travelFacilities.data.value;
    return Boolean(data) && (!data.destinations.length || (!isNextTrip.value && !data.origins.length));
});
const gps = useDriverGpsTracking();
function gpsStatusFor(vehicle) {
    if (demoMode || !vehicle.running) return '';
    return gps.planId.value === vehicle.planId ? gps.status.value : '위치 추적 안 함';
}
watch([authenticated, vehicles], ([signedIn, currentVehicles]) => {
    if (demoMode) return;
    if (signedIn) gps.restore(currentVehicles);
    else gps.stop();
});

// 최초 연결·재연결과 운행 변경 이벤트에만 현재 운행을 다시 조회합니다.
const planRefreshRequested = ref(false);
const planUpdates = useApiQuery(
    () => !demoMode && authenticated.value && planRefreshRequested.value && !operationBusy.value && !restoring.value,
    (_, signal) => loadDriverPlans(signal),
);
const planRetryDelays = [1000, 2000, 4000];
let planRetryAttempt = 0;
// SSE를 받은 뒤 상태 조회 자체가 실패한 경우에만 제한적으로 재시도합니다.
watch(planUpdates.error, (error, _previous, onCleanup) => {
    if (!error || planRetryAttempt >= planRetryDelays.length) return;
    const retry = setTimeout(planUpdates.retry, planRetryDelays[planRetryAttempt++]);
    onCleanup(() => clearTimeout(retry));
});
watch(planUpdates.data, (plans) => {
    if (!plans || !authenticated.value || operationBusy.value || restoring.value) return;
    planRetryAttempt = 0;
    vehicles.value = applyDriverPlans(vehicles.value, plans);
    if (operation.value) {
        const updated = vehicles.value.find((vehicle) => vehicle.id === operation.value.id);
        if (updated?.planId !== operation.value.planId || updated?.running !== operation.value.running
            || (isNextTrip.value && !updated?.canSelectDestination)) {
            operation.value = null;
        }
    }
});
watch(() => !demoMode && authenticated.value && vehicles.value.length > 0, (enabled, _previous, onCleanup) => {
    if (!enabled) return;
    const stream = subscribeDriverPlans({
        onEvent({ event }) {
            if (event === 'certificate-issued') {
                showToast('소독필증이 발급되었습니다.');
                certificateList.refresh();
                historyList.refresh();
                return;
            }
            if (event !== 'connected' && event !== 'travel-plan-changed') return;
            planRetryAttempt = 0;
            if (planRefreshRequested.value) planUpdates.refresh();
            else planRefreshRequested.value = true;
        },
        onAuthError() {
            authenticated.value = false;
            vehicles.value = [];
            operation.value = null;
            showToast('로그인이 만료되었습니다. 다시 로그인해 주세요.', 'warning');
        },
    });
    onCleanup(() => {
        stream.close();
        planRefreshRequested.value = false;
    });
});

// 방문 기록에는 차량 ID와 화면 이름을 남겨 새로고침과 뒤로·앞으로 이동 시 동일한 정보를 다시 조회합니다.
function restoreScreen() {
    if (!authenticated.value) return;
    const query = route.query;
    // 삭제된 차량 등록·이동경로 화면 등의 과거 URL은 서비스 첫 화면으로 정리합니다.
    if (query.screen != null && !SERVICE_SCREENS.includes(query.screen)) {
        router.replace({ path: route.path, query: {} });
        return;
    }
    selectedVehicle.value =
        vehicles.value.find((vehicle) => String(vehicle.id) === query.vehicle)?.plate ?? vehicles.value[0]?.plate ?? '';
    selectedRecord.value = typeof query.record === 'string' ? query.record : '';
    month.value = typeof query.month === 'string' ? query.month : '';
    viewingHistoryRecord.value = Boolean(selectedRecord.value);
}
watch(() => route.query, restoreScreen);

async function show(next, replace = false) {
    if (!authenticated.value && !['identity', 'home'].includes(next)) return;
    const query =
        next === 'home' || next === 'identity'
            ? {}
            : {
                  screen: next,
                  vehicle: activeVehicle.value ? String(activeVehicle.value.id) : undefined,
                  record: selectedRecord.value || undefined,
                  month: month.value || undefined,
              };
    await router[replace ? 'replace' : 'push']({ path: route.path, query });
    await nextTick();
    heading.value?.focus();
}

// 운행 상태가 조회된 차량은 모드와 관계없이 같은 확인창에서 시작·종료합니다.
function requestOperation(vehicle, nextTrip = false) {
    if (typeof vehicle.running !== 'boolean' || vehicle.operationEnabled === false || operationBusy.value || !authenticated.value) return;
    if (nextTrip && !vehicle.canSelectDestination) return;
    isNextTrip.value = nextTrip;
    operation.value = vehicle;
    operationError.value = '';
    destinationFacilityId.value = '';
}
async function confirmOperation() {
    if (!operation.value || operationBusy.value || !authenticated.value) return;
    operationError.value = '';
    let travelRoute;
    if (needsDestination.value) {
        // 목록이 없으면 확인창의 로딩·오류·빈 목록 안내만 남기고 요청하지 않습니다.
        if (!travelFacilities.data.value || hasNoTravelFacilities.value) return;
        if (destinationFacilityId.value === '') {
            operationError.value = '도착지를 선택해 주세요.';
            return;
        }
        // 다음 운행은 서버가 진입 승인 시설을 출발지로 지정합니다.
        if (!isNextTrip.value) {
            travelRoute = {
                originFacilityId: travelFacilities.data.value.origins[0].facilityId,
                destinationFacilityId: destinationFacilityId.value,
            };
        }
    }
    operationBusy.value = true;
    const vehicle = operation.value;
    const firstPosition = !demoMode && !isEndingRun.value ? gps.captureStartPosition() : null;
    try {
        let updated;
        if (isNextTrip.value) updated = await startNextDriverPlan(vehicle, destinationFacilityId.value);
        else if (demoMode) updated = await api.setRunning(vehicle.id, !vehicle.running, travelRoute);
        else updated = await setDriverRunning(vehicle, !vehicle.running, travelRoute);
        if (operation.value !== vehicle || !authenticated.value) return;
        vehicles.value = vehicles.value.map((item) => (item.id === updated.id ? updated : item));
        operation.value = null;
        if (isNextTrip.value) showToast('다음 도착지를 저장했습니다.');
        else showToast(updated.running ? '운행을 시작했습니다.' : '운행을 종료했습니다.');
        if (!demoMode) {
            if (updated.running) gps.start(updated, firstPosition);
            else gps.stop(vehicle.planId);
        }
    } catch (error) {
        if (isNextTrip.value && error.response?.status === 409) {
            operation.value = null;
            showToast('운행 상태가 변경되어 다시 조회합니다.', 'warning');
            planRefreshRequested.value = true;
        } else {
            operationError.value = apiMessage(error, '운행 상태를 변경하지 못했습니다. 다시 시도해 주세요.');
        }
    } finally {
        operationBusy.value = false;
    }
}

const certificateList = useApiQuery(() => {
    if (
        !authenticated.value ||
        demoMode ||
        !activeVehicle.value ||
        screen.value !== 'certificate' ||
        selectedRecord.value
    )
        return null;
    return { vehicleId: activeVehicle.value.id, page: 0, size: 1 };
}, loadDriverCertificates);
// 이력에 있는 월을 기존 기간 선택 상자에 채웁니다.
const historyList = useApiQuery(
    () =>
        authenticated.value &&
        !demoMode &&
        activeVehicle.value &&
        screen.value === 'history' && {
            vehicleId: activeVehicle.value.id,
        },
    (params, signal) => loadAllPages(loadDriverCertificates, params, signal),
);
const detail = useApiQuery(
    () =>
        authenticated.value &&
        !demoMode &&
        screen.value === 'certificate' &&
        (selectedRecord.value || certificateList.data.value?.items[0]?.id),
    loadDriverCertificate,
);
const records = computed(() =>
    demoMode
        ? api.listCertificates(selectedVehicle.value || vehicles.value[0]?.plate)
        : (historyList.data.value?.items ?? []),
);
const history = computed(() => records.value.filter((record) => !month.value || record.month === month.value));
const periods = computed(() =>
    [...new Set(records.value.map((record) => record.month).filter(Boolean))].sort().reverse(),
);
function periodLabel(period) {
    const [year, number] = period.split(/[.-]/);
    return `${year}년 ${Number(number)}월`;
}
// 목록의 요약 정보와 별도로, 현재 선택한 필증의 상세를 조회합니다.
const certificate = computed(() => {
    if (!demoMode) return detail.data.value;
    const record = selectedRecord.value
        ? records.value.find((item) => item.id === selectedRecord.value)
        : records.value[0];
    return record ? api.getCertificate(record.id) : null;
});
// 조회한 상세값을 공통 양식의 항목에 맞춰 전달합니다.
const certificateDetails = computed(() => {
    const record = certificate.value;
    if (!record) return null;
    return {
        name: record.name,
        plate: record.plate,
        phone: record.phone,
        purpose: record.type,
        route: record.route,
        facility: record.site,
        date: record.date,
        treatment: record.treatment,
        region: record.disinfectionRegion,
        completion: '완료',
    };
});

// 첫 번째 차량을 조회 대상으로 두고, 이전 필증 선택을 초기화합니다.
function openCertificate() {
    selectedVehicle.value = vehicles.value[0]?.plate || '';
    selectedRecord.value = '';
    viewingHistoryRecord.value = false;
    show('certificate');
}

const identityRetryMessage = '본인인증이 완료되지 않았습니다. 다시 시도해 주세요.';

function identityErrorMessage(error) {
    switch (error.response?.data?.code) {
        case 'IDENTITY_VERIFICATION_EXPIRED':
            return '본인인증 요청이 만료되었습니다. 다시 시작해 주세요.';
        case 'IDENTITY_VERIFICATION_NOT_FOUND':
        case 'IDENTITY_VERIFICATION_FAILED':
            return identityRetryMessage;
        case 'EXTERNAL_AUTH_ERROR':
            return '본인인증 서버에 연결하지 못했습니다. 잠시 후 다시 시도해 주세요.';
        default:
            return apiMessage(error, '본인인증을 완료하지 못했습니다. 다시 시도해 주세요.');
    }
}

async function completeIdentity() {
    if (busy.value) return;
    if (demoMode) {
        vehicles.value = api.listVehicles();
        sessionStorage.setItem(DEMO_SESSION_KEY, 'true');
        await show('home', true);
        authenticated.value = true;
        return;
    }
    if (!useMockIdentity && !portOneConfigured) {
        showToast('본인인증 서비스를 이용할 수 없습니다. 관리자에게 문의해 주세요.', 'error');
        return;
    }
    if (!window.crypto?.randomUUID) {
        showToast('본인인증은 보안 연결이 필요합니다. HTTPS 주소에서 다시 시도해 주세요.', 'warning');
        return;
    }
    busy.value = true;
    try {
        const request = await requestDriverIdentity('CERTIFICATE');
        if (!useMockIdentity) {
            let completed;
            try {
                completed = await startPortOne(request, 'certificate');
            } catch {
                showToast('본인인증 창을 열지 못했습니다. 연결 상태와 팝업 설정을 확인해 주세요.', 'error');
                return;
            }
            if (completed === undefined) return;
            if (!completed) {
                showToast(identityRetryMessage, 'warning');
                return;
            }
        }
        await finishIdentity(request.authRequestId);
    } catch (error) {
        showToast(identityErrorMessage(error), 'error');
    } finally {
        busy.value = false;
    }
}

async function finishIdentity(id) {
    await verifyDriverIdentity(id);
    vehicles.value = await loadDriverVehicles();
    await show('home', true);
    authenticated.value = true;
}

// 외부 인증에서 복귀할 때 요청 ID를 검증하고, 기존 세션은 차량 조회 성공 후 복원합니다.
onMounted(async () => {
    if (demoMode) {
        if (sessionStorage.getItem(DEMO_SESSION_KEY) === 'true') {
            vehicles.value = api.listVehicles();
            authenticated.value = true;
            restoreScreen();
        }
        return;
    }
    try {
        busy.value = true;
        const returned = useMockIdentity ? undefined : consumePortOneRedirect();
        if (returned === undefined) {
            if (restoring.value && (await restoreSession('driver'))) {
                vehicles.value = await loadDriverVehicles();
                authenticated.value = true;
                restoreScreen();
            }
            return;
        }
        if (!returned) {
            showToast(identityRetryMessage, 'warning');
            return;
        }
        if (!returned.completed) {
            // 인증 단계는 유지하고, 복귀한 외부 인증의 결과를 토스트로 알립니다.
            showToast(identityRetryMessage, 'warning');
            return;
        }
        await finishIdentity(returned.id);
    } catch (error) {
        showToast(identityErrorMessage(error), 'error');
    } finally {
        restoring.value = false;
        busy.value = false;
    }
});

async function signOutDriver() {
    if (busy.value) return;
    busy.value = true;
    authenticated.value = false;
    vehicles.value = [];
    selectedVehicle.value = '';
    selectedRecord.value = '';
    operation.value = null;
    sessionStorage.removeItem(DEMO_SESSION_KEY);
    await show('identity', true);
    try {
        if (!demoMode) await logout('driver');
    } catch {
        showToast('서버 로그아웃을 확인하지 못했습니다.', 'warning');
    } finally {
        busy.value = false;
    }
}

// 브라우저 캐시로 복귀하거나 방문 기록을 이동하면 인증과 차량 상태를 다시 확인합니다.
async function recheckSession(event) {
    if (event.type === 'pageshow' && !event.persisted) return;
    if (!authenticated.value || busy.value || restoring.value) return;
    operation.value = null;
    if (demoMode) {
        authenticated.value = sessionStorage.getItem(DEMO_SESSION_KEY) === 'true';
        if (authenticated.value) vehicles.value = api.listVehicles();
        return;
    }
    restoring.value = true;
    try {
        authenticated.value = await restoreSession('driver');
        if (authenticated.value) vehicles.value = await loadDriverVehicles();
    } catch (error) {
        authenticated.value = false;
        showToast(identityErrorMessage(error), 'error');
    } finally {
        restoring.value = false;
    }
}
onMounted(() => {
    window.addEventListener('popstate', recheckSession);
    window.addEventListener('pageshow', recheckSession);
});
onUnmounted(() => {
    window.removeEventListener('popstate', recheckSession);
    window.removeEventListener('pageshow', recheckSession);
});

// 상세에서 이력으로 복귀하는 경우 기존 월 필터를 유지합니다.
function openHistory() {
    if (viewingHistoryRecord.value) {
        selectedRecord.value = '';
        show('history');
        return;
    }
    month.value = '';
    show('history');
}

// 이력 항목의 번호로 필증을 찾고, 닫기 버튼이 이력 화면으로 돌아가도록 기록합니다.
function selectRecord(id) {
    selectedRecord.value = id;
    viewingHistoryRecord.value = true;
    show('certificate');
}

// 이력 선택을 해제한 뒤 소독필증 화면으로 돌아갑니다.
function closeHistory() {
    viewingHistoryRecord.value = false;
    selectedRecord.value = '';
    show('certificate');
}
</script>

<template>
    <SessionLoading v-if="restoring" />
    <main v-else class="admin-auth driver-auth">
        <section
            class="admin-auth__panel driver-panel"
            :class="'driver-panel--' + screen"
            aria-labelledby="driver-heading"
        >
            <!-- 화면 단계와 관계없이 카드 상단에 공통 로고를 표시합니다. -->
            <AuthBrand />
            <h1 id="driver-heading" ref="heading" tabindex="-1">{{ TITLES[screen] }}</h1>

            <!-- 본인인증을 통과한 운전자만 서비스 선택 화면을 열 수 있습니다. -->
            <template v-if="screen === 'home'">
                <div class="driver-intro">
                    <span class="driver-shield" aria-hidden="true">
                        <svg
                            viewBox="0 0 48 48"
                            width="48"
                            height="48"
                            fill="none"
                            stroke="currentColor"
                            stroke-width="5"
                            stroke-linecap="round"
                            stroke-linejoin="round"
                        >
                            <path d="M24 3 42 11v12c0 10-7 18-18 22C13 41 6 33 6 23V11Z" />
                            <path d="m17 25 5 5 8-11" />
                        </svg>
                    </span>
                    <h2>운전자 서비스</h2>
                    <p>이용하실 서비스를 선택해주세요</p>
                </div>
                <div class="driver-intro__actions">
                    <button class="admin-auth__action" :disabled="busy" @click="openCertificate()">
                        소독필증 조회 &gt;
                    </button>
                    <button class="admin-auth__action admin-auth__action--secondary" @click="show('vehicles')">
                        내 차량 관리 &gt;
                    </button>
                </div>
                <button v-if="authenticated" class="admin-auth__back" :disabled="busy" @click="signOutDriver">
                    로그아웃
                </button>
                <p v-if="!demoMode && vehicles.length" class="driver-note">
                    운행 중에는 위치 권한을 사용해 이동 경로를 자동 기록합니다.
                </p>
            </template>

            <IdentityPanel
                v-else-if="screen === 'identity'"
                :busy="busy"
                @complete="completeIdentity"
                :show-close="false"
            />

            <!-- 차량번호를 각 카드의 고유 key로 사용합니다. 카드가 보낸 이벤트는 이 화면에서 처리합니다. -->
            <template v-else-if="screen === 'vehicles'">
                <h2 class="driver-vehicles__title">등록 차량</h2>
                <div class="driver-vehicles__list">
                    <DriverVehicleCard
                        v-for="vehicle in vehicles"
                        :key="vehicle.plate"
                        :vehicle="vehicle"
                        :busy="operationBusy"
                        :gps-status="gpsStatusFor(vehicle)"
                        @operation="requestOperation(vehicle)"
                        @select-destination="requestOperation(vehicle, true)"
                        @track="gps.start(vehicle)"
                    />
                </div>
                <div class="driver-vehicles__footer">
                    <p v-if="!vehicles.length" class="admin-auth__message" role="status">등록된 차량이 없습니다.</p>
                    <button class="admin-auth__back" @click="show('home')">운전자 서비스로</button>
                </div>
            </template>

            <!-- 필증이 있는 경우에만 상세 표를 그리고, 행 제목의 scope로 값과 제목을 연결합니다. -->
            <template v-else-if="screen === 'certificate'">
                <label class="admin-auth__field driver-certificate__select"
                    >차량 선택
                    <span class="driver-select">
                        <select
                            v-model="selectedVehicle"
                            @change="
                                selectedRecord = '';
                                show('certificate', true);
                            "
                        >
                            <option value="" disabled>차량 조회</option>
                            <option v-for="vehicle in vehicles" :key="vehicle.plate">{{ vehicle.plate }}</option>
                        </select>
                        <ChevronDown class="driver-select-arrow" :size="18" aria-hidden="true" />
                    </span>
                </label>
                <DisinfectionCertificate
                    v-if="certificate"
                    :serial="certificate.number ?? certificate.id"
                    :details="certificateDetails"
                />
                <ApiQueryStatus
                    v-else-if="certificateList.pending.value || certificateList.error.value"
                    :pending="certificateList.pending.value"
                    :error="certificateList.error.value"
                    @retry="certificateList.retry"
                />
                <ApiQueryStatus
                    v-else-if="detail.pending.value || detail.error.value"
                    :pending="detail.pending.value"
                    :error="detail.error.value"
                    @retry="detail.retry"
                />
                <p v-else class="admin-auth__message" role="status">이 차량의 발급된 소독필증이 없습니다.</p>
                <div class="driver-certificate__actions">
                    <button class="admin-auth__action" @click="openHistory">이전 소독필증 보기</button>
                    <button
                        class="admin-auth__action admin-auth__action--secondary"
                        @click="viewingHistoryRecord ? openHistory() : show('home')"
                    >
                        닫기
                    </button>
                </div>
            </template>

            <!-- 월을 바꾸면 계산된 이력 목록이 갱신됩니다. 각 행은 해당 필증을 여는 버튼입니다. -->
            <template v-else>
                <label class="admin-auth__field driver-history__select"
                    >발급 기간
                    <span class="driver-select">
                        <select v-model="month" @change="show('history', true)">
                            <option value="">기간 선택</option>
                            <option v-for="period in periods" :key="period" :value="period">
                                {{ periodLabel(period) }}
                            </option>
                        </select>
                        <ChevronDown class="driver-select-arrow" :size="18" aria-hidden="true" />
                    </span>
                </label>
                <button
                    v-for="record in history"
                    :key="record.id"
                    class="driver-history__record"
                    @click="selectRecord(record.id)"
                >
                    <span>{{ record.date }}</span><span class="driver-badge">발급 완료</span>
                    <span class="driver-history__site">{{ record.site }}</span><span aria-hidden="true">›</span>
                </button>
                <ApiQueryStatus
                    v-if="historyList.pending.value || historyList.error.value"
                    :pending="historyList.pending.value"
                    :error="historyList.error.value"
                    @retry="historyList.retry"
                />
                <p v-else-if="!history.length" class="admin-auth__message" role="status">
                    선택한 기간의 발급 이력이 없습니다.
                </p>
                <button class="admin-auth__back" @click="closeHistory">뒤로</button>
            </template>
            <AppConfirmDialog
                class="driver-operation-dialog"
                :model-value="Boolean(operation)"
                :title="isNextTrip ? '다음 도착지 선택' : operationLabel + ' 확인'"
                :confirm-text="isNextTrip ? '확인' : operationLabel"
                :busy="operationBusy"
                busy-label="운행 상태 변경 중"
                :error="operationError"
                @cancel="operation = null"
                @confirm="confirmOperation"
            >
                <!-- 진입 승인 후에는 운행을 이어갈 목적지만 선택합니다. -->
                <p class="driver-operation-dialog__message">
                    {{ isNextTrip ? '진입한 시설에서 출발할 다음 도착지를 선택해 주세요.' : `정말 운행을 ${isEndingRun ? '종료' : '시작'}하겠습니까?` }}
                </p>
                <p v-if="!demoMode && needsDestination && !isNextTrip">
                    위치 권한을 허용하면 운행 중 이동 경로를 기록합니다.
                </p>
                <template v-if="needsDestination">
                    <ApiQueryStatus
                        v-if="travelFacilities.pending.value || travelFacilities.error.value"
                        :pending="travelFacilities.pending.value"
                        :error="travelFacilities.error.value"
                        @retry="travelFacilities.retry"
                    />
                    <template v-else-if="hasNoTravelFacilities">
                        <p role="status">선택할 수 있는 시설이 없습니다.</p>
                        <button type="button" class="inline-feedback__retry" @click="travelFacilities.retry">
                            다시 시도
                        </button>
                    </template>
                    <label v-else-if="travelFacilities.data.value" class="admin-auth__field driver-operation-dialog__field">
                        도착지
                        <span class="driver-select">
                            <select v-model="destinationFacilityId" :disabled="operationBusy">
                                <option value="" disabled>도착지 선택</option>
                                <option
                                    v-for="facility in travelFacilities.data.value.destinations"
                                    :key="facility.facilityId"
                                    :value="facility.facilityId"
                                >
                                    {{ facility.facilityName }}
                                </option>
                            </select>
                            <ChevronDown class="driver-select-arrow" :size="18" aria-hidden="true" />
                        </span>
                    </label>
                </template>
            </AppConfirmDialog>
            <!-- 인증과 로그아웃 처리에는 공통 로딩 표시를 사용합니다. -->
            <ApiQueryStatus :pending="busy" label="운전자 요청 처리 중" />
        </section>
    </main>
</template>
