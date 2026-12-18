import axios from 'axios';

// 개발 서버의 /api 프록시와 운영의 API 주소에서 같은 경로를 사용합니다.
const API_BASE_URL = import.meta.env.VITE_API_BASE_URL || '/api';
export const api = axios.create({ baseURL: API_BASE_URL, timeout: 15000 });

export function apiUrl(path) {
    const base = API_BASE_URL.endsWith('/') ? API_BASE_URL.slice(0, -1) : API_BASE_URL;
    return path.startsWith('/') ? base + path : base + '/' + path;
}

// 일반 실행은 서버에 연결합니다. 시연은 팀원이 명시적으로 선택한 경우에만 사용합니다.
export const isDemoMode = () => import.meta.env.VITE_API_MODE === 'demo';

// 탭 보관함에는 요청 경로에 쓸 식별자만 저장합니다. 액세스 토큰은 메모리에, 재발급 토큰은 서버 쿠키에 둡니다.
let session = null;
let renewal = null;
const storageKey = (kind) => 'mseok.browser-tab.' + kind;
export const hasStoredSession = (kind) => Boolean(sessionStorage.getItem(storageKey(kind)));
export const getAccessToken = () => session?.accessToken ?? null;

async function refreshSessionToken(targetSession, failedToken) {
    if (!targetSession || session !== targetSession) return null;
    // 화면과 SSE에서 동시에 401을 받아도 서버에서 한 번만 갱신하도록 같은 Promise를 기다립니다.
    if (failedToken === targetSession.accessToken && renewal?.session !== targetSession) {
        const pending = browserAction(targetSession.id, 'refresh')
            .then(({ accessToken }) => {
                if (session === targetSession) targetSession.accessToken = accessToken;
            })
            .catch((refreshError) => {
                if (session === targetSession && [400, 401, 403].includes(refreshError.response?.status)) {
                    session = null;
                    sessionStorage.removeItem(storageKey(targetSession.kind));
                }
                throw refreshError;
            })
            .finally(() => {
                if (renewal?.promise === pending) renewal = null;
            });
        renewal = { session: targetSession, promise: pending };
    }
    if (renewal?.session === targetSession) await renewal.promise;
    return session === targetSession ? targetSession.accessToken : null;
}

export async function refreshAccessToken(failedToken) {
    const active = session;
    if (!active) return null;
    return refreshSessionToken(active, failedToken ?? active.accessToken);
}

async function browserAction(id, action, body) {
    const envelope = await api.post('/auth/browser/' + id + '/' + action, body, {
        publicRequest: true,
        withCredentials: true,
        headers: { 'X-Mseok-Browser': '1' },
    });
    if (action === 'logout') return;
    if (envelope?.code !== 'SUCCESS' || !envelope.data?.accessToken) throw new Error('Invalid session response');
    return envelope.data;
}

export async function startSession(kind, action, payload) {
    const id = window.crypto.randomUUID();
    const tokens = await browserAction(id, action, payload);
    session = { id, kind, accessToken: tokens.accessToken };
    sessionStorage.setItem(storageKey(kind), id);
}

export async function restoreSession(kind) {
    const id = sessionStorage.getItem(storageKey(kind));
    if (!id) return false;
    if (session?.id === id) return true;
    try {
        const tokens = await browserAction(id, 'refresh');
        if (sessionStorage.getItem(storageKey(kind)) !== id) return false;
        session = { id, kind, accessToken: tokens.accessToken };
        return true;
    } catch (error) {
        if (![400, 401, 403].includes(error.response?.status)) throw error;
        if (sessionStorage.getItem(storageKey(kind)) === id) sessionStorage.removeItem(storageKey(kind));
        return false;
    }
}

export async function logout(kind) {
    const id = sessionStorage.getItem(storageKey(kind));
    sessionStorage.removeItem(storageKey(kind));
    if (session?.kind === kind) session = null;
    if (!id) return;
    // 토큰 갱신 응답이 먼저 쿠키를 교체한 다음, 로그아웃에서 해당 쿠키를 삭제합니다.
    if (renewal?.session.id === id) await renewal.promise.catch(() => undefined);
    await browserAction(id, 'logout');
}

api.interceptors.request.use((config) => {
    if (!config.publicRequest && session) {
        config.sentSession = session;
        config.sentAccessToken = session.accessToken;
        config.headers.set('Authorization', `Bearer ${session.accessToken}`);
    }
    return config;
});

api.interceptors.response.use(
    (response) => response.data,
    async (error) => {
        const { config, response } = error;
        const sent = config?.sentSession;
        if (response?.status !== 401 || !sent || session !== sent || config.signal?.aborted || config.retried) {
            throw error;
        }

        await refreshSessionToken(sent, config.sentAccessToken);
        if (session !== sent) throw error;
        config.retried = true;
        return api(config);
    },
);

export function apiMessage(error, fallback) {
    switch (error.response?.status) {
        case 401:
            return '로그인이 만료되었습니다. 다시 로그인해 주세요.';
        case 403:
            return '해당 기능을 사용할 권한이 없습니다.';
        case 429:
            return '요청이 많습니다. 잠시 후 다시 시도해 주세요.';
        default:
            return fallback;
    }
}
