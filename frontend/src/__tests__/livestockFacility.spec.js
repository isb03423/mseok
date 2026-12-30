import { flushPromises, mount } from '@vue/test-utils';
import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { createMemoryHistory, createRouter } from 'vue-router';

// 모든 자료는 합성 자료입니다.
const authRequestId = '9aec9618-85ae-45cc-8fbd-57725a86c94c';
const success = (data) => ({ data: { code: 'SUCCESS', data } });
const profile = { userId: 7, userName: '합성 담당자', role: 'LIVESTOCK_ADMIN', facilityId: 2, facilityName: '합성 축산시설' };
const arrival = (visitId, extra) => ({
    visitId, arrivedAt: '2026-12-23T09:00:00+09:00', plateNumber: '00가000' + visitId, vehicleType: 'VT01',
    judgmentReason: 'DISINFECT_OK', certificateId: 30 + visitId, validUntil: '2026-12-30T09:00:00+09:00',
    routeFrom: '합성 거점', routeTo: '합성 축산시설', decision: null, decisionReason: null, canDecide: true, ...extra,
});
const blocked = arrival(2, {
    plateNumber: null, vehicleType: null, judgmentReason: 'UNREGISTERED', certificateId: null, validUntil: null,
    routeFrom: null, routeTo: null, canDecide: false,
});

function httpError(config, status, detail) {
    const error = new Error('http ' + status);
    error.config = config;
    error.response = { status, data: { code: 'ACCESS_DENIED', detail } };
    return Promise.reject(error);
}

let view;
let transport;
let handlers;
let items;
let streamController;
let streamSignal;
let requestVerification;
let LivestockFacilityView;

async function setup(env = {}) {
    vi.resetModules();
    vi.stubEnv('VITE_API_MODE', 'api');
    vi.stubEnv('VITE_MOCK_DRIVER_IDENTITY', 'false');
    vi.stubEnv('VITE_PORTONE_STORE_ID', 'store-test');
    vi.stubEnv('VITE_PORTONE_CHANNEL_KEY', 'channel-key-test');
    for (const [key, value] of Object.entries(env)) vi.stubEnv(key, value);
    const { api } = await import('../api/client.js');
    api.defaults.adapter = transport;
    LivestockFacilityView = (await import('../views/LivestockFacilityView.vue')).default;
}

// 첫 변환은 5초를 넘길 수 있어 제한 시간이 더 긴 준비 단계에서 끝낸다.
beforeAll(() => import('../views/LivestockFacilityView.vue'), 30_000);

beforeEach(() => {
    // 한국 시간으로 자정에 화면을 열어 오늘 도착한 차량이 표시되는지 확인합니다.
    vi.setSystemTime(new Date('2026-12-23T00:00:00+09:00'));
    window.history.replaceState(null, '', '/livestock');
    items = [arrival(1), blocked];
    handlers = {
        '/auth/livestock/identity/requests': () => success({ authRequestId }),
        '/livestock-verify': () => success({ accessToken: 'test-livestock-token' }),
        '/auth/me': () => success(profile),
        '/livestock/visits': () => success({ items, pageInfo: { page: 0, totalPages: 1 } }),
        '/notifications': () => success({ items: [], unreadCount: 0, latestNotificationId: 0 }),
        '/entry-decision': () => success({}),
        '/logout': () => ({}),
    };
    transport = vi.fn(async (config) => {
        const key = Object.keys(handlers)
            .find((path) => config.url === path || (path !== '/auth/me' && config.url.endsWith(path)));
        if (!key) throw new Error(`Unexpected API call: ${config.url}`);
        return handlers[key](config);
    });
    requestVerification = vi.fn(async () => ({ identityVerificationId: authRequestId }));
    vi.stubGlobal('PortOne', { requestIdentityVerification: requestVerification });
    vi.stubGlobal('fetch', vi.fn(async (_url, { signal }) => {
        streamSignal = signal;
        return {
            ok: true, status: 200,
            body: new ReadableStream({
                start(controller) {
                    streamController = controller;
                    signal.addEventListener('abort', () => controller.close(), { once: true });
                },
            }),
        };
    }));
});

afterEach(() => {
    vi.useRealTimers();
    view?.unmount();
    view = undefined;
    sessionStorage.clear();
    window.history.replaceState(null, '', '/');
    vi.unstubAllEnvs();
    vi.unstubAllGlobals();
});

async function mountView(path = '/livestock') {
    const router = createRouter({
        history: createMemoryHistory(),
        routes: [{ path: '/livestock', component: LivestockFacilityView }],
    });
    await router.push(path);
    view = mount(LivestockFacilityView, { global: { plugins: [router], stubs: { AuthBrand: true } } });
    await flushPromises();
}

const click = async (label, selector) => {
    const root = selector ? view.get(selector) : view;
    await root.findAll('button').find((button) => button.text() === label).trigger('click');
    await flushPromises();
};
const hasButton = (label) => view.findAll('.livestock-arrival button').some((button) => button.text() === label);
const calls = (suffix) => transport.mock.calls.filter(([config]) => config.url.endsWith(suffix));
const listCalls = () => calls('/livestock/visits').length;
const dialog = '.livestock-decision-dialog';

async function signIn() {
    await mountView();
    await click('본인인증 시작');
}
async function push(text) {
    streamController.enqueue(new TextEncoder().encode(text));
    await flushPromises();
}

describe('축산관계시설 본인인증', () => {
    it('livestock 세션과 PortOne scope를 쓰고 운전자 저장 키를 건드리지 않는다', async () => {
        sessionStorage.setItem('driver.identity-request', 'keep');
        sessionStorage.setItem('mseok.browser-tab.driver', 'keep');
        await setup();
        requestVerification.mockImplementation(async () => {
            expect(sessionStorage.getItem('livestock.identity-request')).toContain(authRequestId);
            return { identityVerificationId: authRequestId };
        });
        await signIn();
        expect(calls('/livestock-verify')[0][0].headers['X-Mseok-Browser']).toBe('1');
        expect(sessionStorage.getItem('mseok.browser-tab.livestock')).toBeTruthy();
        expect(sessionStorage.getItem('driver.identity-request')).toBe('keep');
        expect(sessionStorage.getItem('mseok.browser-tab.driver')).toBe('keep');
        expect(view.text()).toContain('합성 축산시설');
    });

    // 미등록 안내는 팝업에만 표시되고, 확인 후에는 로그인 화면에서 다시 인증할 수 있습니다.
    it('미등록 번호의 403은 팝업으로 안내하고 인증 화면에 머문다', async () => {
        await setup();
        const message = '등록된 축산관계시설 관리자가 아닙니다. 통합관리자에게 등록을 요청해 주세요.';
        handlers['/livestock-verify'] = (config) => httpError(config, 403, message);
        await signIn();
        expect(view.get('h1').text()).toBe('축산관계시설 로그인');
        expect(view.get('.livestock-identity-notice').text()).toContain(message);
        await click('확인', '.livestock-identity-notice');
        expect(view.text()).not.toContain(message);
        expect(view.text()).toContain('본인인증 시작');
        expect(listCalls()).toBe(0);
    });

    it('이동형 인증에서 돌아오면 저장한 요청을 검증한다', async () => {
        sessionStorage.setItem('livestock.identity-request', JSON.stringify({ id: authRequestId }));
        window.history.replaceState(null, '', '/livestock?identityVerificationId=' + authRequestId);
        await setup();
        await mountView();
        expect(JSON.parse(calls('/livestock-verify')[0][0].data)).toEqual({ authRequestId });
        expect(view.text()).toContain('합성 축산시설');
    });
});

describe('도착 차량 목록과 판정', () => {
    it('도착일과 조회조건을 함께 적용해 다른 페이지의 차량도 찾는다', async () => {
        await setup();
        // 같은 달의 다른 날짜는 제외하고 두 번째 페이지에서 선택한 날짜의 차량을 찾습니다.
        handlers['/livestock/visits'] = ({ params }) => success({
            items: params.page === 0 ? [arrival(1), arrival(4, { arrivedAt: '2026-11-29T23:59:00+09:00' })] : [
                arrival(3, { arrivedAt: '2026-11-30T23:50:00+09:00', judgmentReason: 'REDISINFECT_OK' }),
                { ...blocked, arrivedAt: '2026-11-30T09:00:00+09:00' },
                arrival(5, { arrivedAt: '2026-11-30T10:00:00+09:00', judgmentReason: 'CERTIFICATE_USED',
                    judgment: 'UNFULFILLED', canDecide: false }),
            ],
            pageInfo: { page: params.page, totalPages: 2 },
        });
        await signIn();
        const date = view.get('input[type="date"]');
        expect(date.element.value).toBe('2026-12-23');
        expect(view.findAll('.livestock-arrival')).toHaveLength(1);
        await date.setValue('2026-11-30');
        await flushPromises();
        expect(view.findAll('.livestock-arrival')).toHaveLength(3);
        // 사용된 필증도 필증 없음으로 표시하고 해당 조건을 해제하면 목록에서 제외합니다.
        expect(view.text()).toContain('소독필증 없음');
        // 필증 유효 조건은 재소독을 완료한 차량도 포함합니다.
        await view.get('input[value="UNREGISTERED"]').setValue(false);
        await view.get('input[value="NO_RECORD"]').setValue(false);
        await flushPromises();
        expect(view.findAll('.livestock-arrival')).toHaveLength(1);
        expect(view.get('.livestock-arrival').text()).toContain('00가0003');
    });

    it('알림을 읽으면 종의 숫자를 줄이고 모두 읽으면 배지를 숨긴다', async () => {
        await setup();
        // 서버 응답에 읽음 상태를 반영해 저장 후 재조회에서도 건수가 유지되는지 확인합니다.
        const alerts = [{ notificationId: 1, title: '첫 알림' }, { notificationId: 2, title: '둘째 알림' }];
        handlers['/notifications'] = () => success({
            items: alerts, unreadCount: alerts.filter((item) => !item.isRead).length, latestNotificationId: 2,
        });
        handlers['/notifications/1/read'] = () => success(Object.assign(alerts[0], { isRead: true }));
        handlers['/notifications/read-all'] = () => success(alerts.forEach((item) => { item.isRead = true; }));
        await signIn();
        expect(view.get('.ops-header__badge').text()).toBe('2');
        await view.get('.ops-header__bell').trigger('click');
        await click('읽음');
        expect(view.get('.ops-header__badge').text()).toBe('1');
        await click('모두 읽음');
        expect(view.find('.ops-header__badge').exists()).toBe(false);
    });

    it('canDecide인 차량에만 승인·거절 버튼이 있고 통제 차량은 상태 문구를 보여 준다', async () => {
        await setup();
        await signIn();
        // 목록 화면에는 큰 제목으로 시설명, 목록 제목으로 도착 차량을 표시합니다.
        expect(view.get('h1').text()).toBe(profile.facilityName);
        expect(view.get('.driver-vehicles__title h2').text()).toBe('도착 차량');
        expect(view.text()).not.toContain(profile.userName);
        const [valid, unregistered] = view.findAll('.livestock-arrival');
        expect(valid.get('.driver-badge').text()).toBe('소독필증 유효');
        expect(valid.text()).toContain('진입 승인');
        expect(unregistered.text()).toContain('미등록 차량');
        expect(unregistered.text()).toContain('번호 미인식');
        expect(unregistered.findAll('button')).toHaveLength(0);
    });

    it.each(['목적지 불일치', '사용 완료'])('%s인 필증에는 진입 승인·거절 버튼이 없다', async (approvalBlockedReason) => {
        items = [arrival(1, { judgment: 'FULFILLED', canDecide: false, canApprove: false, approvalBlockedReason })];
        await setup();
        await signIn();
        const card = view.get('.livestock-arrival');
        expect(card.get('.driver-badge').text()).toBe(approvalBlockedReason);
        expect(card.find('.livestock-arrival__actions').exists()).toBe(false);
        expect(card.findAll('button').map((button) => button.text())).toEqual(['필증 상세']);
    });

    it('목적지를 확인할 수 없는 필증은 거절할 수 있다', async () => {
        items = [arrival(1, { canApprove: false, approvalBlockedReason: '목적지 미확인' })];
        await setup();
        await signIn();
        const card = view.get('.livestock-arrival');
        expect(card.get('.driver-badge').text()).toBe('목적지 미확인');
        const action = (label) => card.findAll('button').find((button) => button.text() === label);
        expect(action('진입 승인').element.disabled).toBe(true);
        expect(action('진입 거절').element.disabled).toBe(false);
    });

    it('취소하면 요청하지 않고, 빈 거절 사유와 255자 초과는 막는다', async () => {
        await setup();
        await signIn();
        await click('진입 승인');
        await click('취소', dialog);
        await click('진입 거절');
        await view.get(dialog + ' textarea').setValue('   ');
        await click('거절', dialog);
        expect(view.get(dialog).text()).toContain('거절 사유를 입력해 주세요.');
        await view.get(dialog + ' textarea').setValue('가'.repeat(256));
        await click('거절', dialog);
        expect(view.get(dialog).text()).toContain('255자');
        expect(calls('/entry-decision')).toHaveLength(0);

        await view.get(dialog + ' textarea').setValue('  합성 사유  ');
        await click('거절', dialog);
        expect(JSON.parse(calls('/entry-decision')[0][0].data)).toEqual({ decision: 'REJECTED', reason: '합성 사유' });
    });

    it('처리 중에는 한 번만 요청하고 끝나면 다시 조회한다', async () => {
        await setup();
        let resolve;
        handlers['/entry-decision'] = () => new Promise((done) => { resolve = done; });
        await signIn();
        await click('진입 승인');
        const confirm = view.get(dialog).findAll('button').find((button) => button.text() === '승인');
        confirm.element.click();
        confirm.element.click();
        await flushPromises();
        expect(calls('/entry-decision')).toHaveLength(1);
        expect(JSON.parse(calls('/entry-decision')[0][0].data)).toEqual({ decision: 'APPROVED', reason: null });
        const before = listCalls();
        resolve(success({}));
        await flushPromises();
        expect(listCalls()).toBe(before + 1);
    });

    it('409이면 서버 안내를 표시하고 목록을 다시 조회한다', async () => {
        await setup();
        handlers['/entry-decision'] = (config) => httpError(config, 409, '이미 처리된 방문입니다.');
        await signIn();
        const before = listCalls();
        await click('진입 승인');
        await click('승인', dialog);
        expect(view.get('.livestock-notice').text()).toContain('이미 처리된 방문입니다.');
        expect(listCalls()).toBe(before + 1);
    });

    it('notification, resync, 재연결마다 다시 조회한다', async () => {
        await setup();
        await signIn();
        // 읽지 않은 알림이 들어오기 전에는 숫자 배지를 숨깁니다.
        expect(view.find('.ops-header__badge').exists()).toBe(false);
        let before = listCalls();
        items = [arrival(3), ...items];
        await push('id: 5\nevent: notification\ndata: {"notificationId":5,"title":"합성 알림"}\n\n');
        expect(listCalls()).toBe(before + 1);
        expect(view.text()).toContain('00가0003');
        expect(view.get('.ops-header__badge').text()).toBe('1');

        before = listCalls();
        await push('event: resync\ndata: {}\n\n');
        expect(listCalls()).toBe(before + 1);

        before = listCalls();
        vi.useFakeTimers();
        streamController.close();
        await vi.advanceTimersByTimeAsync(60000);
        vi.useRealTimers();
        await flushPromises();
        expect(listCalls()).toBeGreaterThan(before);
    });

    it('필증 상세를 공통 양식으로 보여 주고 목록으로 돌아온다', async () => {
        await setup();
        handlers['/certificates/31'] = () => success({
            certificateId: 31, certificateNo: 'DEMO-31', plateNumber: '00가0001', vehicleType: 'VT01',
            facilityName: '합성 거점', disinfectedAt: '2026-12-22T09:00:00+09:00', status: 'VALID',
        });
        await signIn();
        await click('필증 상세');
        expect(view.get('.disinfection-certificate').text()).toContain('DEMO-31');
        expect(view.get('.disinfection-certificate').text()).toContain('2026.12.22 09:00');
        await click('목록으로');
        expect(view.findAll('.livestock-arrival')).toHaveLength(2);
    });

    it('조회 중, 빈 목록, 조회 오류를 구분한다', async () => {
        await setup();
        let settle;
        handlers['/livestock/visits'] = () => new Promise((resolve, reject) => { settle = { resolve, reject }; });
        await signIn();
        expect(view.find('.loading-modal').exists()).toBe(true);
        expect(view.text()).not.toContain('도착한 차량이 없습니다.');
        settle.reject(new Error('offline'));
        await flushPromises();
        expect(view.text()).toContain('정보를 불러오지 못했습니다.');
        expect(view.text()).not.toContain('도착한 차량이 없습니다.');
        await click('다시 시도');
        settle.resolve(success({ items: [], pageInfo: { totalPages: 0 } }));
        await flushPromises();
        expect(view.text()).toContain('도착한 차량이 없습니다.');
    });

    it('로그아웃하면 알림 연결을 닫고 차량 정보를 지운다', async () => {
        await setup();
        await signIn();
        await click('로그아웃');
        expect(streamSignal.aborted).toBe(true);
        expect(view.text()).not.toContain('00가0001');
        expect(view.text()).toContain('본인인증 시작');
        expect(sessionStorage.getItem('mseok.browser-tab.livestock')).toBeNull();
    });

    it('401이면 알림 연결을 닫고 차량 정보를 지운다', async () => {
        await setup();
        await signIn();
        handlers['/livestock/visits'] = (config) => httpError(config, 401, '만료');
        handlers['/refresh'] = (config) => httpError(config, 401, '만료');
        await push('event: resync\ndata: {}\n\n');
        expect(streamSignal.aborted).toBe(true);
        expect(view.text()).not.toContain('00가0001');
        expect(view.text()).toContain('본인인증 시작');
    });
});

describe('실시간 연결 복구', () => {
    it('알림 목록 조회에 실패해도 스트림을 열고 새 도착을 반영한다', async () => {
        await setup();
        handlers['/notifications'] = (config) => httpError(config, 500, '합성 오류');
        await signIn();
        expect(fetch).toHaveBeenCalledTimes(1);
        const before = listCalls();
        await push('id: 5\nevent: notification\ndata: {"notificationId":5}\n\n');
        expect(listCalls()).toBe(before + 1);
    });

    it('토큰 갱신이 잠깐 실패해도 로그인이 유지되면 스트림을 다시 연다', async () => {
        await setup();
        // 재연결을 기다리는 동안에도 도착 기록과 같은 조회일을 유지합니다.
        vi.useFakeTimers({ now: Date.now(), toFake: ['Date', 'setTimeout', 'clearTimeout'] });
        handlers['/refresh'] = (config) => httpError(config, 500, '합성 오류');
        fetch.mockImplementationOnce(async () => ({ ok: false, status: 401 }));
        try {
            await signIn();
            expect(fetch).toHaveBeenCalledTimes(1);
            await vi.advanceTimersByTimeAsync(5000);
            await flushPromises();
            expect(fetch).toHaveBeenCalledTimes(2);
            expect(view.text()).toContain('00가0001');
        } finally {
            vi.useRealTimers();
        }
    });
});

describe('뒤로·앞으로 캐시 복귀', () => {
    const restorePage = async (persisted = true) => {
        window.dispatchEvent(Object.assign(new Event('pageshow'), { persisted }));
        await flushPromises();
    };

    it('다른 문서에서 로그아웃했으면 차량 정보를 지운다', async () => {
        await setup();
        await signIn();
        sessionStorage.removeItem('mseok.browser-tab.livestock');
        await restorePage(false);
        expect(view.text()).toContain('00가0001');
        await restorePage();
        expect(streamSignal.aborted).toBe(true);
        expect(view.text()).not.toContain('00가0001');
        expect(view.text()).toContain('본인인증 시작');
        const { getAccessToken } = await import('../api/client.js');
        expect(getAccessToken()).toBeNull();
    });

    it('로그인이 남아 있으면 담당자 정보부터 다시 읽는다', async () => {
        await setup();
        await signIn();
        handlers['/auth/me'] = () => success({ ...profile, facilityName: '합성 다른 시설' });
        await restorePage();
        expect(view.text()).toContain('합성 다른 시설');
        expect(view.text()).toContain('00가0001');
        view.unmount();
        const before = transport.mock.calls.length;
        await restorePage();
        expect(transport.mock.calls.length).toBe(before);
        view = undefined;
    });

    it('데모 모드에서 로그아웃 상태면 인증 화면을 보여 준다', async () => {
        await setup({ VITE_API_MODE: 'demo' });
        await signIn();
        await restorePage();
        expect(view.text()).toContain('12가 3456');
        sessionStorage.removeItem('mseok.livestock.demo-authenticated');
        await restorePage();
        expect(view.text()).not.toContain('12가 3456');
    });
});

describe('축산관계시설 데모 모드', () => {
    it('만료 차량을 숨기고 미등록 차량의 상태와 진입 판정을 표시한다', async () => {
        await setup({ VITE_API_MODE: 'demo' });
        await signIn();
        // 만료 차량 카드는 숨기고 미등록 차량에 기존 만료 안내 색상을 사용합니다.
        const badges = view.findAll('.livestock-arrival .driver-badge');
        expect(badges.map((badge) => badge.text())).toContain('소독필증 유효');
        expect(view.findAll('.livestock-arrival')).toHaveLength(3);
        expect(view.text()).not.toContain('소독필증 만료');
        expect(view.text()).not.toContain('유효기간');
        expect(view.text()).not.toContain('차량 통제');
        expect(badges.find((badge) => badge.text() === '미등록 차량').classes())
            .toContain('livestock-badge--warning');
        expect(badges.filter((badge) => badge.classes().includes('livestock-badge--danger')).map((badge) => badge.text()))
            .toEqual(['소독필증 없음']);
        await click('필증 상세');
        expect(view.find('.disinfection-certificate').exists()).toBe(true);
        await click('목록으로');
        await click('진입 승인');
        await click('승인', dialog);
        // 유효 필증은 번호 옆에 유지하고, 진입 결과는 도착 시간 옆에 표시합니다.
        const decidedCard = view.get('.livestock-arrival:has(.livestock-arrival__time .driver-badge)');
        expect(decidedCard.get('.livestock-arrival__time .driver-badge').text()).toBe('진입 승인');
        expect(decidedCard.get('.driver-vehicle__heading .driver-badge').text()).toBe('소독필증 유효');
        expect(hasButton('진입 승인')).toBe(false);
        expect(transport).not.toHaveBeenCalled();
    });
});
