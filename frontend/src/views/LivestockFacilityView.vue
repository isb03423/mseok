<!-- 축산관계시설 관리자 화면 -->

<script setup>
import { Bell, LogOut } from 'lucide-vue-next';
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue';
import AppConfirmDialog from '../components/AppConfirmDialog.vue';
import AppPagination from '../components/AppPagination.vue';
import ApiQueryStatus from '../components/ApiQueryStatus.vue';
import AuthBrand from '../components/AuthBrand.vue';
import DisinfectionCertificate from '../components/DisinfectionCertificate.vue';
import IdentityPanel from '../components/IdentityPanel.vue';
import InlineFeedback from '../components/InlineFeedback.vue';
import SessionLoading from '../components/SessionLoading.vue';
import { requestLivestockIdentity, verifyLivestockIdentity } from '../api/auth.js';
import { apiMessage, getAccessToken, hasStoredSession, isDemoMode, logout, restoreSession } from '../api/client.js';
import { decideArrival, loadArrivalCertificate, loadArrivals } from '../api/livestock.js';
import { createLivestockDemoApi } from '../api/livestockDemoApi.js';
import {
    datePart, displayDateTime, displayDisinfectionRegion, getData, loadNotifications, markAllNotificationsRead,
    markNotificationRead, vehicleTypes,
} from '../api/operations.js';
import { consumePortOneRedirect, portOneConfigured, startPortOne, useMockIdentity } from '../api/portone.js';
import { useApiQuery } from '../composables/useApiQuery.js';
import { useNotificationStream } from '../composables/useNotificationStream.js';
import { showToast } from '../utils/feedback.js';

const demoMode = isDemoMode();
const demo = demoMode ? createLivestockDemoApi() : null;
const DEMO_SESSION_KEY = 'mseok.livestock.demo-authenticated';
const PAGE_SIZE = 10;
// 승인과 거절의 가능 여부는 서버의 판정 결과를 따릅니다.
const STATUSES = {
    DISINFECT_OK: ['소독필증 유효', 'normal'],
    REDISINFECT_OK: ['소독필증 유효', 'normal'],
    NO_RECORD: ['소독필증 없음', 'danger'],
    UNREGISTERED: ['미등록 차량', 'warning'],
    NO_REDISINFECT_AFTER_RISK: ['재소독 미확인', 'danger'],
    RECOGNITION_FAIL: ['번호판 인식 실패', 'danger'],
};
const DECIDED = { APPROVED: ['진입 승인', 'normal'], REJECTED: ['진입 거절', 'danger'] };
// 판정 후에도 카드 상단에는 차량의 필증 상태를 표시합니다.
const statusOf = (item) =>
    ((!DECIDED[item.decision] && (item.canDecide || item.judgment === 'FULFILLED') && item.approvalBlockedReason)
        ? [item.approvalBlockedReason, 'danger']
        : STATUSES[item.judgmentReason]) ?? ['확인 필요', 'warning'];
// 진입 판정 후에도 유효한 필증의 색을 카드 테두리에 표시합니다.
const hasDecidedWithValidCertificate = (item) =>
    (item.decision === 'APPROVED' || item.decision === 'REJECTED') &&
    (item.judgmentReason === 'DISINFECT_OK' || item.judgmentReason === 'REDISINFECT_OK');
const routeText = (item) => [item.routeFrom, item.routeTo].filter(Boolean).join(' → ');

const profile = ref(null);
const busy = ref(false);
const restoring = ref(!demoMode && hasStoredSession('livestock'));
const identityError = ref('');
const identityNotice = ref('');
const heading = ref(null);
const page = ref(1);
// 화면을 열거나 초기화할 때 한국 시간 기준 오늘 도착한 차량부터 보여 줍니다.
const arrivalDate = ref(datePart(new Date()));
const arrivalConditions = [
    { value: 'DISINFECT_OK', label: '소독필증 유효', tone: 'normal' },
    { value: 'UNREGISTERED', label: '미등록 차량', tone: 'warning' },
    { value: 'NO_RECORD', label: '소독필증 없음', tone: 'danger' },
];
const allArrivalConditions = arrivalConditions.map(({ value }) => value);
const selectedArrivalConditions = ref([...allArrivalConditions]);
// 세 조건이 모두 켜져 있으면 기존 전체 목록을 그대로 조회합니다.
const hasConditionFilter = computed(() => selectedArrivalConditions.value.length !== allArrivalConditions.length);
const hasArrivalFilter = computed(() => Boolean(arrivalDate.value || hasConditionFilter.value));
const certificateId = ref(null);
const dialog = ref(null);
const reason = ref('');
const dialogError = ref('');
const deciding = ref(false);
const notice = ref('');
const alertsOpen = ref(false);
const readingAlerts = ref(false);
// 알림 스트림은 연결을 시작할 때 이 객체를 읽으므로 로그인할 때 값을 채웁니다.
const account = {};

async function focusHeading() {
    await nextTick();
    heading.value?.focus();
}

// useApiQuery는 오류를 문구로 바꾸므로, 로그인이 끝난 응답은 여기에서 먼저 처리합니다.
async function guard(request, signal) {
    try {
        return await request;
    } catch (error) {
        if (!signal?.aborted && isSignedOut(error)) expireSession(error);
        throw error;
    }
}
const isSignedOut = (error) => !demoMode && ([401, 403].includes(error.response?.status) || !getAccessToken());

const arrivals = useApiQuery(
    () => Boolean(profile.value) && {
        page: hasArrivalFilter.value ? 0 : page.value - 1,
        date: arrivalDate.value,
        conditions: hasConditionFilter.value ? selectedArrivalConditions.value : null,
    },
    async ({ page: index, date, conditions }, signal) => {
        if (conditions?.length === 0) return { items: [], pageInfo: { totalPages: 0 } };
        // 일반 목록과 날짜별 조회 모두 만료 필증 차량을 카드로 표시하지 않습니다.
        const load = async (page) => {
            const result = demo ? demo.loadArrivals() : await guard(loadArrivals({ page, size: PAGE_SIZE }, signal), signal);
            // 과거 사용 완료 판정도 카드와 조회 조건에 똑같이 필증 없음으로 반영합니다.
            const items = result.items.filter((item) => item.judgmentReason !== 'EXPIRED').map((item) =>
                item.judgmentReason === 'CERTIFICATE_USED' ? { ...item, judgmentReason: 'NO_RECORD' } : item,
            );
            return { ...result, items };
        };
        const first = await load(index);
        if (!date && !conditions) return first;
        // 도착일과 상태를 함께 적용해 서버의 다른 페이지에 있는 차량도 조회합니다.
        const matches = (item) =>
            (!date || datePart(item.arrivedAt) === date) &&
            (!conditions || conditions.includes(
                item.judgmentReason === 'REDISINFECT_OK' ? 'DISINFECT_OK' : item.judgmentReason,
            ));
        const items = first.items.filter(matches);
        for (let next = 1; next < first.pageInfo?.totalPages && !signal.aborted; next++) {
            const result = await load(next);
            items.push(...result.items.filter(matches));
        }
        return { items, pageInfo: { totalPages: Math.ceil(items.length / PAGE_SIZE) } };
    },
);
const visibleArrivals = computed(() => {
    const items = arrivals.data.value?.items ?? [];
    return hasArrivalFilter.value ? items.slice((page.value - 1) * PAGE_SIZE, page.value * PAGE_SIZE) : items;
});
const certificateQuery = useApiQuery(
    () => Boolean(profile.value) && certificateId.value,
    async (id, signal) => (demo ? demo.loadArrivalCertificate(id) : guard(loadArrivalCertificate(id, signal), signal)),
);
const notifications = useApiQuery(
    () => !demoMode && Boolean(profile.value),
    (_, signal) => guard(loadNotifications({ size: 10 }, signal), signal),
);
// 초기 조회와 실시간 알림이 갱신하는 서버의 읽지 않은 건수를 사용합니다.
const unreadCount = computed(() => notifications.data.value?.unreadCount ?? 0);
async function readAlerts(item) {
    if (readingAlerts.value || item?.isRead || (item == null && !unreadCount.value)) return;
    const currentProfile = profile.value;
    readingAlerts.value = true;
    try {
        if (item) await guard(markNotificationRead(item.notificationId));
        else await guard(markAllNotificationsRead());
        const current = notifications.data.value;
        if (!current || profile.value !== currentProfile) return;
        // 서버에서 저장을 확인한 뒤 배지와 목록을 함께 갱신합니다.
        const items = current.items.map((entry) =>
            !item || entry.notificationId === item.notificationId ? { ...entry, isRead: true } : entry,
        );
        const wasUnread = current.items.some((entry) => entry.notificationId === item?.notificationId && !entry.isRead);
        notifications.data.value = {
            ...current,
            items,
            unreadCount: item ? Math.max(0, unreadCount.value - Number(wasUnread)) : 0,
        };
        notifications.refresh();
    } catch (error) {
        if (profile.value === currentProfile) showToast(apiMessage(error, '알림 읽음 처리에 실패했습니다.'), 'error');
    } finally {
        readingAlerts.value = false;
    }
}
const { stop, connectionMessage } = useNotificationStream({
    enabled: () => !demoMode && Boolean(profile.value),
    account,
    notifications,
    onChange: () => arrivals.refresh(),
    keepAlive: true,
});

// 새 도착으로 페이지 수가 바뀌어도 보던 페이지를 유지하고, 범위를 벗어난 때만 마지막 페이지로 옮깁니다.
watch(arrivals.data, (result) => {
    const last = Math.max(1, result?.pageInfo?.totalPages ?? 1);
    if (result && page.value > last) page.value = last;
});

const certificate = computed(() => certificateQuery.data.value);
const certificateNotice = computed(() => {
    if (certificate.value?.status === 'USED') return '사용 완료된 소독필증입니다.';
    if (certificate.value?.status === 'EXPIRED') return '만료된 소독필증입니다.';
    return undefined;
});
const certificateDetails = computed(() => {
    const record = certificate.value;
    return record && {
        name: record.maskedDriverName,
        phone: record.maskedDriverPhone,
        plate: record.plateNumber,
        purpose: vehicleTypes[record.vehicleType] ?? record.vehicleType,
        route: routeText(record),
        region: displayDisinfectionRegion(record),
        facility: record.facilityName,
        treatment: record.disinfectionNote,
        date: displayDateTime(record.disinfectedAt),
        completion: '완료',
    };
});

function openCertificate(id) {
    certificateId.value = id;
    focusHeading();
}
function closeCertificate() {
    certificateId.value = null;
    focusHeading();
}

function requestDecision(item, decision) {
    if (deciding.value || !item.canDecide || (decision === 'APPROVED' && item.canApprove === false)) return;
    reason.value = '';
    dialogError.value = '';
    notice.value = '';
    dialog.value = { item, decision };
}

async function confirmDecision() {
    const request = dialog.value;
    if (!request || deciding.value) return;
    const rejecting = request.decision === 'REJECTED';
    const text = reason.value.trim();
    if (rejecting && (!text || text.length > 255)) {
        dialogError.value = text ? '거절 사유는 255자 이내로 입력해 주세요.' : '거절 사유를 입력해 주세요.';
        return;
    }
    dialogError.value = '';
    deciding.value = true;
    const body = { decision: request.decision, reason: rejecting ? text : null };
    try {
        if (demo) demo.decideArrival(request.item.visitId, body);
        else await decideArrival(request.item.visitId, body);
        if (dialog.value !== request) return;
        dialog.value = null;
        showToast(rejecting ? '진입을 거절했습니다.' : '진입을 승인했습니다.');
    } catch (error) {
        if (dialog.value !== request) return;
        const detail = error.response?.data?.detail;
        if (isSignedOut(error)) expireSession(error);
        else if (error.response?.status === 409) {
            // 이미 판정할 수 없는 방문이므로 창을 닫고 목록 위에 사유를 남깁니다.
            dialog.value = null;
            notice.value = detail || '이미 처리된 방문입니다.';
        } else dialogError.value = detail || apiMessage(error, '판정을 저장하지 못했습니다. 다시 시도해 주세요.');
    } finally {
        deciding.value = false;
        arrivals.refresh();
        if (!demo && !rejecting) notifications.refresh();
    }
}

// 화면에 남은 시설·차량 정보를 모두 지우고 알림 연결을 닫습니다.
function resetScreen() {
    stop();
    profile.value = null;
    page.value = 1;
    arrivalDate.value = datePart(new Date());
    selectedArrivalConditions.value = [...allArrivalConditions];
    certificateId.value = null;
    alertsOpen.value = false;
    dialog.value = null;
    reason.value = '';
    dialogError.value = '';
    notice.value = '';
    sessionStorage.removeItem(DEMO_SESSION_KEY);
}

async function signOut() {
    resetScreen();
    identityError.value = '';
    focusHeading();
    if (demoMode) return;
    try {
        await logout('livestock');
    } catch {
        showToast('로그아웃 처리를 확인하지 못했습니다.', 'warning');
    }
}

function expireSession(error) {
    if (!profile.value) return;
    signOut();
    // 403은 담당 해제처럼 서버가 이유를 주고, 401은 공통 만료 문구를 씁니다.
    identityError.value =
        (error.response?.status === 403 && error.response.data?.detail) ||
        '로그인이 만료되었습니다. 다시 로그인해 주세요.';
}

async function signIn() {
    const user = demo ? demo.profile() : await getData('/auth/me');
    Object.assign(account, user);
    profile.value = user;
    focusHeading();
}

const identityRetryMessage = '본인인증이 완료되지 않았습니다. 다시 시도해 주세요.';
// 서버가 안내 문구를 보내면 화면에 그대로 표시합니다.
const identityMessage = (error) =>
    error.response?.data?.detail || apiMessage(error, '본인인증을 완료하지 못했습니다. 다시 시도해 주세요.');

async function finishIdentity(id) {
    try {
        await verifyLivestockIdentity(id);
    } catch (error) {
        if (error.response?.status !== 403) throw error;
        // 인증을 마친 뒤 관리자 자격이 거절되면 서버 안내를 팝업으로 표시합니다.
        identityNotice.value = identityMessage(error);
        return;
    }
    await signIn();
}

async function completeIdentity() {
    if (busy.value) return;
    identityError.value = '';
    if (demoMode) {
        sessionStorage.setItem(DEMO_SESSION_KEY, 'true');
        await signIn();
        return;
    }
    if (!useMockIdentity && !portOneConfigured) {
        identityError.value = '본인인증 서비스를 이용할 수 없습니다. 관리자에게 문의해 주세요.';
        return;
    }
    if (!window.crypto?.randomUUID) {
        identityError.value = '본인인증은 보안 연결이 필요합니다. HTTPS 주소에서 다시 시도해 주세요.';
        return;
    }
    busy.value = true;
    try {
        const request = await requestLivestockIdentity();
        if (!useMockIdentity) {
            let completed;
            try {
                completed = await startPortOne(request, 'login', 'livestock');
            } catch {
                identityError.value = '본인인증 창을 열지 못했습니다. 연결 상태와 팝업 설정을 확인해 주세요.';
                return;
            }
            if (completed === undefined) return;
            if (!completed) {
                identityError.value = identityRetryMessage;
                return;
            }
        }
        await finishIdentity(request.authRequestId);
    } catch (error) {
        identityError.value = identityMessage(error);
    } finally {
        busy.value = false;
    }
}

// 외부 인증에서 돌아오면 요청 ID를 검증하고, 아니면 이 탭의 기존 로그인을 복원합니다.
onMounted(async () => {
    if (demoMode) {
        if (sessionStorage.getItem(DEMO_SESSION_KEY) === 'true') await signIn();
        return;
    }
    try {
        busy.value = true;
        const returned = useMockIdentity ? undefined : consumePortOneRedirect('livestock');
        if (returned === undefined) {
            if (await restoreSession('livestock')) await signIn();
        } else if (returned?.completed) {
            await finishIdentity(returned.id);
        } else {
            identityError.value = identityRetryMessage;
        }
    } catch (error) {
        identityError.value = identityMessage(error);
    } finally {
        restoring.value = false;
        busy.value = false;
    }
});

// 뒤로·앞으로 캐시에서 돌아온 문서에는 이전 차량 정보와 토큰이 남아 있어, 먼저 지우고 로그인을 다시 확인합니다.
async function recheckSession(event) {
    if (event.type === 'pageshow' && !event.persisted) return;
    if (!profile.value || busy.value || restoring.value) return;
    const demoSignedIn = demoMode && sessionStorage.getItem(DEMO_SESSION_KEY) === 'true';
    resetScreen();
    if (demoMode) {
        if (!demoSignedIn) return;
        sessionStorage.setItem(DEMO_SESSION_KEY, 'true');
        await signIn();
        return;
    }
    restoring.value = true;
    try {
        if (await restoreSession('livestock')) await signIn();
        else await logout('livestock');
    } catch (error) {
        identityError.value = identityMessage(error);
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
</script>

<template>
    <SessionLoading v-if="restoring" />
    <main v-else class="admin-auth driver-auth">
        <section
            class="admin-auth__panel driver-panel livestock-panel"
            :class="{ 'driver-panel--identity': !profile }"
            aria-labelledby="livestock-heading"
        >
            <AuthBrand />
            <!-- 로그인하면 담당 시설명을 화면 제목으로 표시합니다. -->
            <h1 id="livestock-heading" ref="heading" tabindex="-1">
                {{ profile ? (profile.facilityName || '축산관계시설 관리자') : '축산관계시설 로그인' }}
            </h1>

            <template v-if="!profile">
                <IdentityPanel :busy="busy" :show-close="false" @complete="completeIdentity" />
                <InlineFeedback :message="identityError" />
                <AppConfirmDialog
                    class="livestock-identity-notice"
                    :model-value="Boolean(identityNotice)"
                    title="로그인 안내"
                    :dismissible="false"
                    @confirm="identityNotice = ''"
                >
                    <p>{{ identityNotice }}</p>
                </AppConfirmDialog>
            </template>

            <template v-else-if="certificateId">
                <DisinfectionCertificate
                    v-if="certificate"
                    :serial="certificate.certificateNo"
                    :details="certificateDetails"
                    :notice="certificateNotice"
                    :notice-warning="certificate.status !== 'VALID'"
                />
                <ApiQueryStatus
                    v-else
                    :pending="certificateQuery.pending.value"
                    :error="certificateQuery.error.value"
                    @retry="certificateQuery.retry"
                />
                <button type="button" class="admin-auth__back" @click="closeCertificate">목록으로</button>
            </template>

            <template v-else>
                <div class="livestock-panel__toolbar driver-vehicles__title">
                    <h2>도착 차량</h2>
                    <div class="livestock-panel__actions">
                        <input
                            v-model="arrivalDate"
                            class="livestock-panel__month"
                            type="date"
                            aria-label="도착일 조회"
                            @change="page = 1"
                        />
                        <button
                            type="button"
                            class="ops-header__bell"
                            :aria-label="unreadCount ? `알림, 읽지 않은 알림 ${unreadCount}건` : '알림'"
                            aria-haspopup="dialog"
                            @click="alertsOpen = true"
                        >
                            <Bell :size="20" aria-hidden="true" />
                            <span v-if="unreadCount > 0" class="ops-header__badge" aria-hidden="true">
                                {{ unreadCount > 99 ? '99+' : unreadCount }}
                            </span>
                        </button>
                        <button type="button" @click="signOut">
                            <LogOut :size="20" aria-hidden="true" />
                            로그아웃
                        </button>
                    </div>
                </div>
                <div class="livestock-panel__filter" role="group" aria-label="조회조건">
                    <label v-for="condition in arrivalConditions" :key="condition.value" class="livestock-filter-chip">
                        <input
                            v-model="selectedArrivalConditions"
                            type="checkbox"
                            :value="condition.value"
                            :class="'livestock-filter-chip__check--' + condition.tone"
                            @change="page = 1"
                        />
                        {{ condition.label }}
                    </label>
                </div>
                <p v-if="connectionMessage" class="livestock-panel__user" role="status">{{ connectionMessage }}</p>
                <p v-if="notice" class="livestock-notice" role="alert">{{ notice }}</p>
                <ul v-if="visibleArrivals.length" class="driver-vehicles__list livestock-arrivals">
                    <li v-for="item in visibleArrivals" :key="item.visitId">
                        <article
                            class="driver-vehicle livestock-arrival"
                            :class="{ 'livestock-arrival--valid-certificate': hasDecidedWithValidCertificate(item) }"
                        >
                            <div class="driver-vehicle__heading">
                                <h3>{{ item.plateNumber || '번호 미인식' }}</h3>
                                <span
                                    class="driver-badge"
                                    :class="'livestock-badge--' + statusOf(item)[1]"
                                >
                                    {{ statusOf(item)[0] }}
                                </span>
                            </div>
                            <p>{{ vehicleTypes[item.vehicleType] ?? item.vehicleType ?? '차량 용도 미확인' }}</p>
                            <dl class="livestock-arrival__info">
                                <dt>도착</dt>
                                <!-- 완료된 진입 판정은 도착 시간 옆에 표시합니다. -->
                                <dd class="livestock-arrival__time">
                                    <span>{{ displayDateTime(item.arrivedAt) }}</span>
                                    <span
                                        v-if="DECIDED[item.decision]"
                                        class="driver-badge"
                                        :class="'livestock-badge--' + DECIDED[item.decision][1]"
                                    >
                                        {{ DECIDED[item.decision][0] }}
                                    </span>
                                </dd>
                                <template v-if="routeText(item)">
                                    <dt>이동 경로</dt>
                                    <dd>{{ routeText(item) }}</dd>
                                </template>
                                <template v-if="item.decisionReason">
                                    <dt>거절 사유</dt>
                                    <dd>{{ item.decisionReason }}</dd>
                                </template>
                            </dl>
                            <button
                                v-if="item.certificateId != null"
                                type="button"
                                class="admin-auth__action admin-auth__action--secondary livestock-arrival__button"
                                @click="openCertificate(item.certificateId)"
                            >
                                필증 상세
                            </button>
                            <div v-if="item.canDecide" class="livestock-arrival__actions">
                                <button
                                    type="button"
                                    class="admin-auth__action livestock-arrival__button"
                                    :disabled="deciding || item.canApprove === false"
                                    @click="requestDecision(item, 'APPROVED')"
                                >
                                    진입 승인
                                </button>
                                <button
                                    type="button"
                                    class="admin-auth__action admin-auth__action--secondary livestock-arrival__button"
                                    :disabled="deciding"
                                    @click="requestDecision(item, 'REJECTED')"
                                >
                                    진입 거절
                                </button>
                            </div>
                        </article>
                    </li>
                </ul>
                <p v-else-if="arrivals.data.value" class="admin-auth__message" role="status">도착한 차량이 없습니다.</p>
                <ApiQueryStatus
                    :pending="arrivals.pending.value"
                    :error="arrivals.error.value"
                    @retry="arrivals.retry"
                />
                <AppPagination
                    v-model:current-page="page"
                    :page-count="arrivals.data.value?.pageInfo?.totalPages ?? 1"
                    label="도착 차량 페이지"
                />
                <AppConfirmDialog
                    :model-value="alertsOpen"
                    title="알림"
                    :dismissible="false"
                    @confirm="alertsOpen = false"
                >
                    <button v-if="unreadCount" type="button" :disabled="readingAlerts" @click="readAlerts()">
                        모두 읽음
                    </button>
                    <ApiQueryStatus
                        v-if="notifications.pending.value || notifications.error.value"
                        :pending="notifications.pending.value"
                        :error="notifications.error.value"
                        @retry="notifications.retry"
                    />
                    <ul v-else-if="notifications.data.value?.items.length">
                        <li v-for="item in notifications.data.value.items" :key="item.notificationId">
                            {{ item.title }}
                            <button v-if="!item.isRead" type="button" :disabled="readingAlerts" @click="readAlerts(item)">
                                읽음
                            </button>
                        </li>
                    </ul>
                    <p v-else>알림이 없습니다.</p>
                </AppConfirmDialog>
            </template>

            <AppConfirmDialog
                class="livestock-decision-dialog"
                :model-value="Boolean(dialog)"
                :title="dialog?.decision === 'REJECTED' ? '진입 거절 확인' : '진입 승인 확인'"
                :confirm-text="dialog?.decision === 'REJECTED' ? '거절' : '승인'"
                :confirm-tone="dialog?.decision === 'REJECTED' ? 'danger' : 'primary'"
                :busy="deciding"
                busy-label="판정 저장 중"
                :error="dialogError"
                @cancel="dialog = null"
                @confirm="confirmDecision"
            >
                <p>
                    {{ dialog?.item.plateNumber || '번호 미인식' }} 차량의 진입을
                    {{ dialog?.decision === 'REJECTED' ? '거절' : '승인' }}하겠습니까?
                </p>
                <label v-if="dialog?.decision === 'REJECTED'" class="admin-auth__field">
                    거절 사유
                    <textarea
                        v-model="reason"
                        class="livestock-decision-dialog__reason"
                        rows="3"
                        maxlength="255"
                        required
                        :disabled="deciding"
                    ></textarea>
                </label>
            </AppConfirmDialog>
            <ApiQueryStatus :pending="busy" label="본인인증 처리 중" />
        </section>
    </main>
</template>
