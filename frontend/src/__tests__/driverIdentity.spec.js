import { flushPromises, mount } from '@vue/test-utils';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { createRouter, createMemoryHistory } from 'vue-router';

const authRequestId = '9aec9618-85ae-45cc-8fbd-57725a86c94c';
const success = (data) => ({ data: { code: 'SUCCESS', data } });
let view;
let transport;
let requestVerification;
let DriverLoginView;
let streamController;
let streamFetch;
const viewOptions = { global: { stubs: { AuthBrand: true } } };

beforeEach(async () => {
    vi.resetModules();
    vi.stubEnv('VITE_API_MODE', 'api');
    vi.stubEnv('VITE_MOCK_DRIVER_IDENTITY', 'false');
    vi.stubEnv('VITE_PORTONE_STORE_ID', 'store-test');
    vi.stubEnv('VITE_PORTONE_CHANNEL_KEY', 'channel-key-test');
    window.history.replaceState(null, '', '/driver');

    requestVerification = vi.fn();
    vi.stubGlobal('PortOne', { requestIdentityVerification: requestVerification });
    streamFetch = vi.fn(async (_url, { signal }) => ({
        ok: true, status: 200,
        body: new ReadableStream({
            start(controller) {
                streamController = controller;
                signal.addEventListener('abort', () => controller.close(), { once: true });
            },
        }),
    }));
    vi.stubGlobal('fetch', streamFetch);
    const { api } = await import('../api/client.js');
    transport = vi.fn(async ({ url }) => {
        if (url === '/auth/driver/identity/requests') return success({ authRequestId });
        if (url.endsWith('/driver-verify')) return success({ accessToken: 'test-driver-token' });
        if (url === '/me/vehicles') return success({ vehicles: [] });
        throw new Error(`Unexpected API call: ${url}`);
    });
    api.defaults.adapter = transport;
    DriverLoginView = (await import('../views/DriverLoginView.vue')).default;
});

afterEach(() => {
    view?.unmount();
    sessionStorage.clear();
    window.history.replaceState(null, '', '/');
    vi.unstubAllEnvs();
    vi.unstubAllGlobals();
});

async function mountDriver(path = '/driver') {
    const router = createRouter({
        history: createMemoryHistory(),
        routes: [{ path: '/driver', component: DriverLoginView }],
    });
    await router.push(path);
    view = mount(DriverLoginView, { global: { ...viewOptions.global, plugins: [router] } });
    await flushPromises();
    return router;
}

async function startFrom() {
    await mountDriver();
    await view.get('.driver-intro__actions button').trigger('click');
    await flushPromises();
}

describe('운전자 PortOne 본인인증', () => {
    // 직접 접근하거나 과거의 방문 기록으로 이동해도 본인인증 전에 업무 화면을 열지 않습니다.
    it('직접 접근과 방문 기록 이동을 인증 화면으로 제한한다', async () => {
        const router = await mountDriver('/driver?screen=vehicles');
        expect(view.get('h1').text()).toBe('본인 인증');
        expect(view.findAll('.driver-intro__actions button')).toHaveLength(1);
        await router.push('/driver?screen=certificate');
        await flushPromises();
        expect(view.get('h1').text()).toBe('본인 인증');
        expect(transport).not.toHaveBeenCalled();
    });

    // 이전 URL을 열어도 서버에서 만료된 인증을 되살릴 수 없습니다.
    it('세션 복원 거부 시 본인 인증으로 돌아간다', async () => {
        sessionStorage.setItem('mseok.browser-tab.driver', 'expired-test-session');
        transport.mockRejectedValueOnce({ response: { status: 401 } });
        await mountDriver('/driver?screen=vehicles');
        expect(view.get('h1').text()).toBe('본인 인증');
        expect(view.find('.driver-vehicle').exists()).toBe(false);
        expect(sessionStorage.getItem('mseok.browser-tab.driver')).toBeNull();
    });

    it('백엔드가 발급한 요청 ID로 팝업을 열고 브라우저 로그인 후 조회 화면을 연다', async () => {
        requestVerification.mockResolvedValue({ identityVerificationId: authRequestId });
        await startFrom();

        expect(requestVerification).toHaveBeenCalledWith({
            storeId: 'store-test',
            channelKey: 'channel-key-test',
            identityVerificationId: authRequestId,
            redirectUrl: window.location.origin + '/driver',
            bypass: { inicisUnified: { flgFixedUser: 'N' } },
        });
        expect(transport.mock.calls.map(([config]) => config.url)).toEqual([
            '/auth/driver/identity/requests',
            expect.stringMatching(/^\/auth\/browser\/.+\/driver-verify$/),
            '/me/vehicles',
        ]);
        const [, [verification], [vehicles]] = transport.mock.calls;
        expect(JSON.parse(verification.data)).toEqual({ authRequestId });
        expect(verification.headers.get('X-Mseok-Browser')).toBe('1');
        expect(vehicles.headers.get('Authorization')).toBe('Bearer test-driver-token');
        expect(view.get('h1').text()).toBe('운전자 서비스');
    });

    it('운전자 소독필증에서 발급 시 저장한 소독지역과 기타 지역명을 조회한다', async () => {
        requestVerification.mockResolvedValue({ identityVerificationId: authRequestId });
        transport.mockImplementation(async ({ url }) => {
            if (url === '/auth/driver/identity/requests') return success({ authRequestId });
            if (url.endsWith('/driver-verify')) return success({ accessToken: 'test-driver-token' });
            if (url === '/me/vehicles')
                return success({ vehicles: [{ vehicleId: 1, plateNumber: '00가0000', status: 'ACTIVE' }] });
            if (url === '/me/travel-plans') return success([]);
            if (url === '/me/disinfection-certificates') return success({ items: [{ certificateId: 5 }] });
            if (url === '/me/disinfection-certificates/5') return success({
                certificateId: 5, certificateNo: 'TEST-5', region: '시설 소재지',
                disinfectionZoneType: '관리지역, 기타', regionName: '합성 소독지역',
            });
            throw new Error(`Unexpected API call: ${url}`);
        });
        await startFrom();
        await view.findAll('button').find((button) => button.text() === '소독필증 조회 >').trigger('click');
        await flushPromises();
        expect(view.get('.disinfection-certificate').text()).toContain('소독지역관리지역, 기타 · 합성 소독지역');
    });

    // 운행 조회가 실패해도 기존 본인 차량 및 소독필증 업무 메뉴는 계속 제공합니다.
    it('운행 상태 조회 실패 시 운행 버튼만 비활성화한다', async () => {
        requestVerification.mockResolvedValue({ identityVerificationId: authRequestId });
        transport.mockImplementation(async ({ url }) => {
            if (url === '/auth/driver/identity/requests') return success({ authRequestId });
            if (url.endsWith('/driver-verify')) return success({ accessToken: 'test-driver-token' });
            if (url === '/me/vehicles')
                return success({ vehicles: [{ vehicleId: 1, plateNumber: '00가0000', status: 'ACTIVE' }] });
            throw new Error(`Unexpected API call: ${url}`);
        });
        await startFrom();
        await view
            .findAll('button')
            .find((button) => button.text() === '내 차량 관리 >')
            .trigger('click');
        await flushPromises();
        const card = view.get('.driver-vehicle');
        expect(card.get('[role="status"]').text()).toContain('조회 실패');
        const operationButton = card.findAll('button').find((button) => button.text() === '운행 시작');
        expect(operationButton.attributes()).toHaveProperty('disabled');
        expect(card.text()).toContain('소독필증 조회');
        expect(card.text()).toContain('발급이력 확인');
        expect(transport).toHaveBeenCalledTimes(4);
    });

    // 실제 운행 계획 응답을 모의 운행과 동일한 카드와 확인창에서 처리합니다.
    it('운행 시작과 종료를 확인한 뒤 실제 차량의 운행 API로 요청한다', async () => {
        requestVerification.mockResolvedValue({ identityVerificationId: authRequestId });
        const watchPosition = vi.fn(() => 0);
        const clearWatch = vi.fn();
        vi.stubGlobal('navigator', { geolocation: { watchPosition, clearWatch } });
        let running = false;
        transport.mockImplementation(async ({ url, method }) => {
            if (url === '/auth/driver/identity/requests') return success({ authRequestId });
            if (url.endsWith('/driver-verify')) return success({ accessToken: 'test-driver-token' });
            if (url === '/me/vehicles') return success({ vehicles: [{ vehicleId: 1, plateNumber: '00가0000', status: 'ACTIVE' }] });
            if (url === '/me/travel-plans') return success(running ? [{ vehicleId: 1, planId: 5 }] : []);
            if (method === 'post' && url === '/me/vehicles/1/travel-plan') {
                running = true;
                return success({ vehicleId: 1, planId: 5, status: 'DRIVING' });
            }
            if (method === 'post' && url === '/me/vehicles/1/travel-plan/5/finish') {
                running = false;
                return success({ vehicleId: 1, planId: 5, status: 'ENDED' });
            }
            if (method === 'post' && url === '/me/travel-plans/5/gps-tracks') return success({ trackId: 1 });
            throw new Error(`Unexpected API call: ${url}`);
        });
        await startFrom();
        await view.findAll('button').find((button) => button.text() === '내 차량 관리 >').trigger('click');
        await flushPromises();
        let card = view.get('.driver-vehicle');
        const clickButton = (root, label) => root.findAll('button').find((button) => button.text() === label).trigger('click');
        expect(card.get('[role="status"]').text()).toContain('운행 대기');
        await clickButton(card, '운행 시작');
        expect(watchPosition).not.toHaveBeenCalled();
        await clickButton(view.get('.driver-operation-dialog'), '운행 시작');
        await flushPromises();
        expect(card.get('[role="status"]').text()).toContain('운행 중');
        expect(watchPosition).toHaveBeenCalledTimes(1);
        const timestamp = Date.now();
        const position = { coords: { latitude: 35.1, longitude: 128.2, speed: 10 }, timestamp };
        await watchPosition.mock.calls[0][0](position);
        await flushPromises();
        const gpsCall = transport.mock.calls.find(([config]) => config.url === '/me/travel-plans/5/gps-tracks')[0];
        expect(JSON.parse(gpsCall.data)).toEqual({
            vehicleId: 1, latitude: 35.1, longitude: 128.2,
            recordedAt: new Date(timestamp).toISOString(), speedKmh: 36,
        });
        expect(gpsCall.headers.get('Authorization')).toBe('Bearer test-driver-token');
        expect(card.text()).toContain('GPS 위치 추적 중');

        // 같은 탭의 새로고침은 운행을 다시 시작하지 않고 위치 감시를 복원합니다.
        view.unmount();
        expect(clearWatch).toHaveBeenCalledWith(0);
        await mountDriver('/driver?screen=vehicles');
        expect(watchPosition).toHaveBeenCalledTimes(2);
        card = view.get('.driver-vehicle');
        await clickButton(card, '운행 종료');
        await clickButton(view.get('.driver-operation-dialog'), '운행 종료');
        await flushPromises();
        expect(card.get('[role="status"]').text()).toContain('운행 대기');
        expect(transport.mock.calls.map(([config]) => config.url)).toContain('/me/vehicles/1/travel-plan/5/finish');
        expect(clearWatch).toHaveBeenCalledTimes(2);
        await watchPosition.mock.calls[1][0]({ ...position, timestamp: timestamp + 6000 });
        expect(transport.mock.calls.filter(([config]) => config.url.endsWith('/gps-tracks'))).toHaveLength(1);
    });

    it('위치 권한이 거부되면 운행 상태를 유지하고 위치 전송을 중지한다', async () => {
        requestVerification.mockResolvedValue({ identityVerificationId: authRequestId });
        const watchPosition = vi.fn(() => 1);
        const clearWatch = vi.fn();
        vi.stubGlobal('navigator', { geolocation: { watchPosition, clearWatch } });
        transport.mockImplementation(async ({ url }) => {
            if (url === '/auth/driver/identity/requests') return success({ authRequestId });
            if (url.endsWith('/driver-verify')) return success({ accessToken: 'test-driver-token' });
            if (url === '/me/vehicles') return success({ vehicles: [{ vehicleId: 1, plateNumber: '00가0000', status: 'ACTIVE' }] });
            if (url === '/me/travel-plans') return success([]);
            if (url === '/me/vehicles/1/travel-plan') return success({ vehicleId: 1, planId: 5, status: 'DRIVING' });
            throw new Error(`Unexpected API call: ${url}`);
        });
        await startFrom();
        await view.findAll('button').find((button) => button.text() === '내 차량 관리 >').trigger('click');
        await flushPromises();
        const card = view.get('.driver-vehicle');
        await card.findAll('button').find((button) => button.text() === '운행 시작').trigger('click');
        await view.get('.driver-operation-dialog').findAll('button').find((button) => button.text() === '운행 시작').trigger('click');
        await flushPromises();
        watchPosition.mock.calls[0][1]({ code: 1 });
        await flushPromises();
        expect(clearWatch).toHaveBeenCalledWith(1);
        expect(card.get('[role="status"]').text()).toContain('운행 중');
        expect(card.text()).toContain('GPS 위치 추적 안 함');
        expect(transport.mock.calls.some(([config]) => config.url.endsWith('/gps-tracks'))).toBe(false);
    });

    it('운행 변경 SSE 수신 시 자동 시작된 차량의 GPS를 추적하고 종료하면 중지한다', async () => {
        requestVerification.mockResolvedValue({ identityVerificationId: authRequestId });
        const watchPosition = vi.fn(() => 0);
        const clearWatch = vi.fn();
        vi.stubGlobal('navigator', { geolocation: { watchPosition, clearWatch } });
        let plans = [];
        transport.mockImplementation(async ({ url }) => {
            if (url === '/auth/driver/identity/requests') return success({ authRequestId });
            if (url.endsWith('/driver-verify')) return success({ accessToken: 'test-driver-token' });
            if (url === '/me/vehicles') {
                return success({ vehicles: [{ vehicleId: 1, plateNumber: '00가0000', status: 'ACTIVE' }] });
            }
            if (url === '/me/travel-plans') return success(plans);
            if (url === '/me/travel-plans/11/gps-tracks') return success({ trackId: 1 });
            throw new Error(`Unexpected API call: ${url}`);
        });
        async function emitPlanEvent(event) {
            streamController.enqueue(new TextEncoder().encode(`event: ${event}\ndata: true\n\n`));
            await flushPromises();
        }
        await startFrom();
        expect(streamFetch).toHaveBeenCalledTimes(1);
        expect(streamFetch.mock.calls[0][0]).toContain('/me/travel-plans/stream');
        expect(streamFetch.mock.calls[0][1].headers.Authorization).toBe('Bearer test-driver-token');
        await emitPlanEvent('connected');
        await view.findAll('button').find((button) => button.text() === '내 차량 관리 >').trigger('click');
        expect(watchPosition).not.toHaveBeenCalled();

        plans = [{ vehicleId: 1, planId: 11, status: 'DRIVING' }];
        await emitPlanEvent('travel-plan-changed');
        expect(view.get('.driver-vehicle [role="status"]').text()).toContain('운행 중');
        expect(watchPosition).toHaveBeenCalledTimes(1);
        const timestamp = Date.now();
        await watchPosition.mock.calls[0][0]({ coords: { latitude: 35.1, longitude: 128.2, speed: 5 }, timestamp });
        expect(transport.mock.calls.some(([config]) => config.url === '/me/travel-plans/11/gps-tracks')).toBe(true);
        await emitPlanEvent('travel-plan-changed');
        expect(watchPosition).toHaveBeenCalledTimes(1);

        plans = [];
        await emitPlanEvent('travel-plan-changed');
        expect(view.get('.driver-vehicle [role="status"]').text()).toContain('운행 대기');
        expect(clearWatch).toHaveBeenCalledWith(0);
        const requests = transport.mock.calls.length;
        await watchPosition.mock.calls[0][0]({
            coords: { latitude: 35.2, longitude: 128.3, speed: 5 }, timestamp: timestamp + 6000,
        });
        expect(transport.mock.calls).toHaveLength(requests);
        expect(transport.mock.calls.some(([config]) => config.url === '/me/vehicles/1/travel-plan')).toBe(false);
    });

    it('이미 자동 시작된 운행을 로그인 시 추적하고 권한 거부 뒤에는 명시적으로 다시 연결할 수 있다', async () => {
        requestVerification.mockResolvedValue({ identityVerificationId: authRequestId });
        const watchPosition = vi.fn(() => 0);
        const clearWatch = vi.fn();
        vi.stubGlobal('navigator', { geolocation: { watchPosition, clearWatch } });
        transport.mockImplementation(async ({ url }) => {
            if (url === '/auth/driver/identity/requests') return success({ authRequestId });
            if (url.endsWith('/driver-verify')) return success({ accessToken: 'test-driver-token' });
            if (url === '/me/vehicles') {
                return success({ vehicles: [{ vehicleId: 1, plateNumber: '00가0000', status: 'ACTIVE' }] });
            }
            if (url === '/me/travel-plans') return success([{ vehicleId: 1, planId: 11, status: 'DRIVING' }]);
            throw new Error(`Unexpected API call: ${url}`);
        });
        await startFrom();
        expect(watchPosition).toHaveBeenCalledTimes(1);
        watchPosition.mock.calls[0][1]({ code: 1 });
        expect(clearWatch).toHaveBeenCalledWith(0);
        streamController.enqueue(new TextEncoder().encode('event: connected\ndata: true\n\n'));
        await flushPromises();
        expect(watchPosition).toHaveBeenCalledTimes(1);

        await view.findAll('button').find((button) => button.text() === '내 차량 관리 >').trigger('click');
        await flushPromises();
        await view.get('.driver-vehicle').findAll('button').find((button) => button.text() === 'GPS 추적 시작').trigger('click');
        expect(watchPosition).toHaveBeenCalledTimes(2);
        await view.findAll('button').find((button) => button.text() === '운전자 서비스로').trigger('click');
        await flushPromises();
        await view.findAll('button').find((button) => button.text() === '로그아웃').trigger('click');
        await flushPromises();
        expect(streamFetch.mock.calls[0][1].signal.aborted).toBe(true);
        expect(clearWatch).toHaveBeenCalledTimes(2);
    });

    it('리디렉션으로 돌아오면 응답 파라미터를 지우고 인증 뒤 서비스 화면을 연다', async () => {
        requestVerification.mockResolvedValue(undefined);
        await startFrom();
        expect(transport).toHaveBeenCalledTimes(1);
        expect(JSON.parse(transport.mock.calls[0][0].data)).toEqual({ serviceType: 'CERTIFICATE' });

        view.unmount();
        window.history.replaceState(
            null,
            '',
            `/driver?identityVerificationId=${authRequestId}&identityVerificationTxId=test`,
        );
        await mountDriver();
        await flushPromises();

        expect(window.location.search).toBe('');
        expect(view.get('h1').text()).toBe('운전자 서비스');
        expect(transport).toHaveBeenCalledTimes(3);
    });

    it('취소 후 복귀하면 같은 작업에서 본인인증을 다시 시작할 수 있다', async () => {
        requestVerification.mockResolvedValue(undefined);
        await startFrom();
        view.unmount();
        window.history.replaceState(null, '', '/driver?code=CANCELLED&pgMessage=external-message');
        await mountDriver();
        await flushPromises();

        expect(window.location.search).toBe('');
        expect(view.get('h1').text()).toBe('본인 인증');
        // 인증은 원래 버튼에서 다시 시작하며 취소 안내는 화면 밖의 토스트에만 표시합니다.
        const warnings = [...document.querySelectorAll('.feedback-toast.right:has(.el-notification--warning)')];
        expect(warnings.some((warning) => warning.textContent.includes('다시 시도해 주세요'))).toBe(true);
        expect(view.text()).not.toContain('다시 시도해 주세요');
        expect(transport).toHaveBeenCalledTimes(1);

        requestVerification.mockResolvedValue({ identityVerificationId: authRequestId });
        await view.get('.driver-intro__actions button').trigger('click');
        await flushPromises();
        expect(view.get('h1').text()).toBe('운전자 서비스');
    });
});
