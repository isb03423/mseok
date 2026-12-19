const SCRIPT_URL = 'https://cdn.portone.io/v2/browser-sdk.js';
const RETURN_PARAMS = [
    'identityVerificationId',
    'identityVerificationTxId',
    'code',
    'message',
    'pgCode',
    'pgMessage',
    'txId',
];
const storeId = import.meta.env.VITE_PORTONE_STORE_ID?.trim();
const channelKey = import.meta.env.VITE_PORTONE_CHANNEL_KEY?.trim();
let sdkPromise;

export const useMockIdentity = import.meta.env.DEV && import.meta.env.VITE_MOCK_DRIVER_IDENTITY === 'true';
export const portOneConfigured = Boolean(storeId && channelKey);

// 인증 화면에서만 외부 SDK를 불러옵니다. 네트워크 오류가 나면 다음 요청에서 다시 로드할 수 있습니다.
function loadSdk() {
    if (window.PortOne?.requestIdentityVerification) return Promise.resolve(window.PortOne);
    sdkPromise ??= new Promise((resolve, reject) => {
        const script = document.createElement('script');
        script.src = SCRIPT_URL;
        function fail() {
            script.remove();
            sdkPromise = undefined;
            reject(new Error('본인인증 창을 불러오지 못했습니다.'));
        }
        script.onload = () => {
            if (window.PortOne?.requestIdentityVerification) resolve(window.PortOne);
            else fail();
        };
        script.onerror = fail;
        document.head.append(script);
    });
    return sdkPromise;
}

export async function startPortOne(request, action, scope = 'driver') {
    const requestKey = scope + '.identity-request';
    if (!portOneConfigured) throw new Error('본인인증 서비스가 설정되지 않았습니다.');
    const portOne = await loadSdk();
    const redirectUrl = new URL(window.location.pathname, window.location.origin).href;
    // 이동형 인증을 마치고 돌아왔을 때 원래 요청 ID만 검증합니다. 토큰은 여기에 저장하지 않습니다.
    sessionStorage.setItem(requestKey, JSON.stringify({ id: request.authRequestId, action }));
    try {
        const result = await portOne.requestIdentityVerification({
            storeId,
            channelKey,
            identityVerificationId: request.authRequestId,
            redirectUrl,
            bypass: { inicisUnified: { flgFixedUser: 'N' } },
        });
        if (result === undefined) return undefined;
        sessionStorage.removeItem(requestKey);
        return Boolean(result && result.code === undefined && result.identityVerificationId === request.authRequestId);
    } catch (error) {
        sessionStorage.removeItem(requestKey);
        throw error;
    }
}

export function consumePortOneRedirect(scope = 'driver') {
    const requestKey = scope + '.identity-request';
    const url = new URL(window.location.href);
    const id = url.searchParams.get('identityVerificationId');
    const failed = url.searchParams.has('code');
    if (!url.searchParams.has('identityVerificationId') && !failed) return undefined;
    const raw = sessionStorage.getItem(requestKey);
    sessionStorage.removeItem(requestKey);
    for (const key of RETURN_PARAMS) url.searchParams.delete(key);
    window.history.replaceState(window.history.state, '', url);

    let pending;
    try {
        pending = raw ? JSON.parse(raw) : null;
    } catch {
        return null;
    }
    if (!pending?.id || (id && pending.id !== id)) return null;
    return { id: pending.id, action: pending.action, completed: !failed && pending.id === id };
}
