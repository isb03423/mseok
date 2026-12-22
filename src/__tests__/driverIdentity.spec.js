import { flushPromises, mount } from '@vue/test-utils';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { createRouter, createMemoryHistory } from 'vue-router';

const authRequestId = '9aec9618-85ae-45cc-8fbd-57725a86c94c';
const success = (data) => ({ data: { code: 'SUCCESS', data } });
let view;
let transport;
let requestVerification;
let DriverLoginView;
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
        expect(view.get('h1').text()).toBe('PASS 본인인증');
        expect(view.findAll('.driver-intro__actions button')).toHaveLength(1);
        await router.push('/driver?screen=certificate');
        await flushPromises();
        expect(view.get('h1').text()).toBe('PASS 본인인증');
        expect(transport).not.toHaveBeenCalled();
    });

    // 이전 URL을 열어도 서버에서 만료된 인증을 되살릴 수 없습니다.
    it('세션 복원 거부 시 PASS 본인인증으로 돌아간다', async () => {
        sessionStorage.setItem('mseok.browser-tab.driver', 'expired-test-session');
        transport.mockRejectedValueOnce({ response: { status: 401 } });
        await mountDriver('/driver?screen=vehicles');
        expect(view.get('h1').text()).toBe('PASS 본인인증');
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

    // 실서버 모드에서 확정되지 않은 운행 API 요청을 보내거나 모의 상태를 표시하지 않습니다.
    it('운행 API 미확정 상태에서도 본인 차량 및 소독필증 업무 메뉴를 제공한다', async () => {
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
        expect(card.get('[role="status"]').text()).toContain('API 연동 대기');
        const operationButton = card.findAll('button').find((button) => button.text() === '운행 시작');
        expect(operationButton.attributes()).toHaveProperty('disabled');
        expect(card.text()).toContain('소독필증 조회');
        expect(card.text()).toContain('발급이력 확인');
        expect(transport).toHaveBeenCalledTimes(3);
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
        expect(view.get('h1').text()).toBe('PASS 본인인증');
        // 인증은 원래 버튼에서 다시 시작하며 취소 안내는 화면 밖의 토스트에만 표시합니다.
        expect(document.querySelector('.el-message--warning.is-right').textContent).toContain('다시 시도해 주세요');
        expect(view.text()).not.toContain('다시 시도해 주세요');
        expect(transport).toHaveBeenCalledTimes(1);

        requestVerification.mockResolvedValue({ identityVerificationId: authRequestId });
        await view.get('.driver-intro__actions button').trigger('click');
        await flushPromises();
        expect(view.get('h1').text()).toBe('운전자 서비스');
    });
});
