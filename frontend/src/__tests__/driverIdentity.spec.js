import { flushPromises, mount } from '@vue/test-utils';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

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

async function startFrom(action) {
    view = mount(DriverLoginView, viewOptions);
    await view.findAll('.driver-intro__actions button')[action].trigger('click');
    await view.get('.driver-intro__actions button').trigger('click');
    await flushPromises();
}

describe('운전자 PortOne 본인인증', () => {
    it('이동경로를 선택하면 본인인증 뒤 본인 차량의 운행 경로를 등록하고 종료한다', async () => {
        const registered = { planId: 7, vehicleId: 2, routeFrom: '합성 출발지', routeTo: '합성 목적지',
            startedAt: '2026-12-18T12:00:00+09:00' };
        transport.mockImplementation(async ({ url }) => {
            if (url === '/auth/driver/identity/requests') return success({ authRequestId });
            if (url.endsWith('/driver-verify')) return success({ accessToken: 'test-driver-token' });
            if (url === '/me/vehicles') return success({ vehicles: [{ vehicleId: 2, plateNumber: '00가0000',
                vehicleType: 'VT01', status: 'ACTIVE' }] });
            if (url === '/me/travel-plans') return success([]);
            if (url === '/me/vehicles/2/travel-plan') return success(registered);
            if (url === '/me/vehicles/2/travel-plan/7/finish') return success(registered);
            throw new Error(`Unexpected API call: ${url}`);
        });
        requestVerification.mockResolvedValue({ identityVerificationId: authRequestId });
        await startFrom(2);
        expect(JSON.parse(transport.mock.calls[0][0].data)).toEqual({ serviceType: 'TRAVEL_PLAN' });
        await view.get('#travel-from').setValue('합성 출발지');
        await view.get('#travel-to').setValue('합성 목적지');
        await view.get('form').trigger('submit');
        await flushPromises();
        expect(transport.mock.calls.at(-1)[0].url).toBe('/me/vehicles/2/travel-plan');
        expect(view.get('.driver-travel-plan').text()).toContain('합성 목적지');
        await view.findAll('button').find((button) => button.text() === '운행 종료').trigger('click');
        await flushPromises();
        expect(transport.mock.calls.at(-1)[0].url).toBe('/me/vehicles/2/travel-plan/7/finish');
        expect(view.find('.driver-travel-plan').exists()).toBe(false);
    });

    it('백엔드가 발급한 요청 ID로 팝업을 열고 브라우저 로그인 후 조회 화면을 연다', async () => {
        requestVerification.mockResolvedValue({ identityVerificationId: authRequestId });
        await startFrom(0);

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
        expect(view.get('h1').text()).toBe('내 소독필증');
    });

    it('리디렉션으로 돌아오면 응답 파라미터를 지우고 처음 선택한 등록 화면을 연다', async () => {
        requestVerification.mockResolvedValue(undefined);
        await startFrom(1);
        expect(transport).toHaveBeenCalledTimes(1);
        expect(JSON.parse(transport.mock.calls[0][0].data)).toEqual({ serviceType: 'VEHICLE_REGISTER' });

        view.unmount();
        window.history.replaceState(
            null,
            '',
            `/driver?identityVerificationId=${authRequestId}&identityVerificationTxId=test`,
        );
        view = mount(DriverLoginView, viewOptions);
        await flushPromises();

        expect(window.location.search).toBe('');
        expect(view.get('h1').text()).toBe('차량 등록');
        expect(transport).toHaveBeenCalledTimes(3);
    });

    it('취소 후 복귀하면 같은 작업에서 본인인증을 다시 시작할 수 있다', async () => {
        requestVerification.mockResolvedValue(undefined);
        await startFrom(1);
        view.unmount();
        window.history.replaceState(null, '', '/driver?code=CANCELLED&pgMessage=external-message');
        view = mount(DriverLoginView, viewOptions);
        await flushPromises();

        expect(window.location.search).toBe('');
        expect(view.get('h1').text()).toBe('운전자 본인인증');
        // 인증은 원래 버튼에서 다시 시작하며 취소 안내는 화면 밖의 토스트에만 표시합니다.
        expect(document.querySelector('.el-message--warning.is-right').textContent).toContain('다시 시도해 주세요');
        expect(view.text()).not.toContain('다시 시도해 주세요');
        expect(transport).toHaveBeenCalledTimes(1);

        requestVerification.mockResolvedValue({ identityVerificationId: authRequestId });
        await view.get('.driver-intro__actions button').trigger('click');
        await flushPromises();
        expect(view.get('h1').text()).toBe('차량 등록');
    });
});
