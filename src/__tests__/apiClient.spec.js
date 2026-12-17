import { beforeEach, describe, expect, it, vi } from 'vitest';

const tabKey = 'mseok.browser-tab.admin';
const token = (accessToken) => ({ data: { code: 'SUCCESS', data: { accessToken } } });

// 서로 다른 탭에서 접근하는 상황을 재현하도록 모듈 메모리와 탭 보관함을 따로 초기화합니다.
async function loadClient() {
    vi.resetModules();
    return import('../api/client.js');
}

function expired(config) {
    return Promise.reject(Object.assign(new Error('Expired token'), { config, response: { status: 401 } }));
}

beforeEach(() => sessionStorage.clear());

describe('브라우저 탭 인증', () => {
    it('같은 탭에서만 로그인 복원을 요청하고 웹 저장소에는 탭 식별자만 남긴다', async () => {
        const first = await loadClient();
        first.api.defaults.adapter = async () => token('first-access');
        await first.startSession('admin', 'admin-login', {});
        const tabId = sessionStorage.getItem(tabKey);
        expect(tabId).toMatch(/^[\da-f-]{36}$/);

        const reloaded = await loadClient();
        const transport = vi.fn(async (config) => {
            expect(config.url).toBe('/auth/browser/' + tabId + '/refresh');
            expect(config.withCredentials).toBe(true);
            expect(config.data).toBeUndefined();
            return token('fresh');
        });
        reloaded.api.defaults.adapter = transport;
        expect(await reloaded.restoreSession('admin')).toBe(true);
        expect(transport).toHaveBeenCalledTimes(1);

        sessionStorage.clear();
        const newTab = await loadClient();
        newTab.api.defaults.adapter = transport;
        expect(await newTab.restoreSession('admin')).toBe(false);
        expect(transport).toHaveBeenCalledTimes(1);
    });

    it('동시에 만료된 두 요청에서 토큰을 한 번 갱신하고 각각 다시 조회한다', async () => {
        const { api, startSession } = await loadClient();
        const transport = vi.fn(async (config) => {
            if (config.url.endsWith('/admin-login')) return token('old-access');
            if (config.url.endsWith('/refresh')) return token('fresh');
            if (config.headers.get('Authorization') === 'Bearer old-access') return expired(config);
            expect(config.headers.get('Authorization')).toBe('Bearer fresh');
            return { data: { code: 'SUCCESS', data: config.url } };
        });
        api.defaults.adapter = transport;
        await startSession('admin', 'admin-login', {});

        const results = await Promise.all([api.get('/admin/dashboard'), api.get('/notifications')]);
        expect(results.map((item) => item.data)).toEqual(['/admin/dashboard', '/notifications']);
        const refreshes = transport.mock.calls.filter(([config]) => config.url.endsWith('/refresh'));
        expect(refreshes).toHaveLength(1);
        expect(refreshes[0][0].headers.get('Authorization')).toBeUndefined();
    });

    it('갱신 중 로그아웃하면 새 쿠키를 지우고 기존 업무 요청을 다시 보내지 않는다', async () => {
        const { api, startSession, logout } = await loadClient();
        let resolveRenewal;
        let notifyRenewal;
        const started = new Promise((resolve) => {
            notifyRenewal = resolve;
        });
        const renewal = new Promise((resolve) => {
            resolveRenewal = resolve;
        });
        const requests = [];
        api.defaults.adapter = (config) => {
            requests.push(config.url);
            if (config.url.endsWith('/admin-login')) return Promise.resolve(token('old-access'));
            if (config.url.endsWith('/refresh')) {
                notifyRenewal();
                return renewal;
            }
            if (config.url.endsWith('/logout')) return Promise.resolve({ data: '' });
            return expired(config);
        };
        await startSession('admin', 'admin-login', {});
        const tabId = sessionStorage.getItem(tabKey);
        const lookup = api.get('/admin/dashboard');
        await started;
        const signingOut = logout('admin');
        expect(sessionStorage.getItem(tabKey)).toBeNull();
        resolveRenewal(token('fresh'));

        await expect(lookup).rejects.toThrow('Expired token');
        await signingOut;
        expect(requests).toEqual([
            '/auth/browser/' + tabId + '/admin-login',
            '/admin/dashboard',
            '/auth/browser/' + tabId + '/refresh',
            '/auth/browser/' + tabId + '/logout',
        ]);
    });
});
