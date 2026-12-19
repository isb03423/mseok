import { flushPromises, mount } from '@vue/test-utils';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const authRequestId = '9aec9618-85ae-45cc-8fbd-57725a86c94c';
const success = (data) => ({ data: { code: 'SUCCESS', data } });
const options = { global: { stubs: { AuthBrand: true } } };
let view;
let transport;
let requestVerification;
let AdminLoginView;

beforeEach(async () => {
    vi.resetModules();
    vi.stubEnv('VITE_API_MODE', 'api');
    vi.stubEnv('VITE_MOCK_DRIVER_IDENTITY', 'true');
    vi.stubEnv('VITE_PORTONE_STORE_ID', 'store-test');
    vi.stubEnv('VITE_PORTONE_CHANNEL_KEY', 'channel-key-test');
    window.history.replaceState(null, '', '/');
    requestVerification = vi.fn();
    vi.stubGlobal('PortOne', { requestIdentityVerification: requestVerification });
    const { api } = await import('../api/client.js');
    transport = vi.fn(async ({ url }) => {
        if (url === '/auth/admin/password-reset/identity/requests') return success({ authRequestId });
        if (url === '/auth/admin/password-reset/identity/verify') return success({ resetToken: 'test-reset-token' });
        if (url === '/auth/admin/password-reset/confirm') return { status: 204 };
        throw new Error(`Unexpected API call: ${url}`);
    });
    api.defaults.adapter = transport;
    AdminLoginView = (await import('../views/AdminLoginView.vue')).default;
});

afterEach(() => {
    view?.unmount();
    sessionStorage.clear();
    window.history.replaceState(null, '', '/');
    vi.unstubAllEnvs();
    vi.unstubAllGlobals();
});

function button(label) {
    return view.findAll('button').find((item) => item.text() === label);
}

async function startRecovery() {
    view = mount(AdminLoginView, options);
    await button('비밀번호 찾기').trigger('click');
    await view.get('[autocomplete="username"]').setValue('test-admin');
    await view.get('form').trigger('submit');
    expect(view.get('h1').text()).toBe('관리자 본인인증');
    await button('본인인증 시작').trigger('click');
    await flushPromises();
}

describe('관리자 비밀번호 찾기 PortOne 본인인증', () => {
    it('운전자 모의 인증 설정과 관계없이 실제 인증을 요청하고 재설정 토큰으로 변경한다', async () => {
        requestVerification.mockResolvedValue({ identityVerificationId: authRequestId });
        await startRecovery();

        expect(requestVerification).toHaveBeenCalledWith({
            storeId: 'store-test',
            channelKey: 'channel-key-test',
            identityVerificationId: authRequestId,
            redirectUrl: window.location.origin + '/',
            bypass: { inicisUnified: { flgFixedUser: 'N' } },
        });
        const [[create], [verify]] = transport.mock.calls;
        expect(create.url).toBe('/auth/admin/password-reset/identity/requests');
        expect(JSON.parse(create.data)).toEqual({ loginId: 'test-admin' });
        expect(verify.url).toBe('/auth/admin/password-reset/identity/verify');
        expect(JSON.parse(verify.data)).toEqual({ authRequestId });
        expect(transport).toHaveBeenCalledTimes(2);
        expect(create.headers.get('Authorization')).toBeUndefined();
        for (const input of view.findAll('[autocomplete="new-password"]')) await input.setValue('new-test-password');
        await view.get('form').trigger('submit');
        await flushPromises();
        const [confirm] = transport.mock.calls.at(-1);
        expect(confirm.url).toBe('/auth/admin/password-reset/confirm');
        expect(JSON.parse(confirm.data)).toEqual({
            resetToken: 'test-reset-token', newPassword: 'new-test-password', newPasswordConfirm: 'new-test-password',
        });
        expect(view.find('.admin-auth__result').exists()).toBe(true);
    });

    it('인증 취소 시 비밀번호 재설정 토큰을 요청하지 않는다', async () => {
        requestVerification.mockResolvedValue({ code: 'CANCELLED' });
        await startRecovery();
        expect(transport).toHaveBeenCalledTimes(1);
        expect(view.get('h1').text()).toBe('관리자 본인인증');
        expect(view.find('[autocomplete="new-password"]').exists()).toBe(false);
    });

    it('모바일 인증에서 원래 관리자 요청으로 복귀해 인증 결과를 확인한다', async () => {
        requestVerification.mockResolvedValue(undefined);
        await startRecovery();
        expect(transport).toHaveBeenCalledTimes(1);
        expect(JSON.parse(sessionStorage.getItem('admin.identity-request'))).toEqual({
            id: authRequestId, action: 'test-admin',
        });
        expect(sessionStorage.getItem('driver.identity-request')).toBeNull();
        view.unmount();
        window.history.replaceState(null, '', '/?identityVerificationId=' + authRequestId);
        view = mount(AdminLoginView, options);
        await flushPromises();
        expect(window.location.search).toBe('');
        expect(sessionStorage.getItem('admin.identity-request')).toBeNull();
        expect(transport).toHaveBeenCalledTimes(2);
        expect(view.findAll('[autocomplete="new-password"]')).toHaveLength(2);
    });

    it('운전자 요청 ID를 관리자 화면으로 돌려보내도 검증하지 않는다', async () => {
        sessionStorage.setItem('driver.identity-request', JSON.stringify({ id: authRequestId, action: 'register' }));
        window.history.replaceState(null, '', '/?identityVerificationId=' + authRequestId);
        view = mount(AdminLoginView, options);
        await flushPromises();
        expect(transport).not.toHaveBeenCalled();
        expect(view.find('[autocomplete="new-password"]').exists()).toBe(false);
        expect(sessionStorage.getItem('driver.identity-request')).not.toBeNull();
    });
});
