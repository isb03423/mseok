import { api, restoreSession, startSession } from './client.js';

const publicRequest = { publicRequest: true };

// 공개 인증 API에는 이전 로그인에서 받은 토큰을 보내지 않습니다.
async function postAuth(path, body) {
    return (await api.post(`/auth${path}`, body, publicRequest)).data;
}

export async function loginAdmin(loginId, password) {
    await startSession('admin', 'admin-login', { loginId, password });
    return getAdminProfile();
}

async function getAdminProfile() {
    // 로그인 복원과 일반 로그인 모두 서버가 확인한 현재 계정 정보로 메뉴를 결정합니다.
    const { data: user } = await api.get('/auth/me');
    return {
        id: user.loginId,
        role: user.role,
        organization: user.organizationName || user.facilityName,
        name: user.userName,
        facilityId: user.facilityId,
    };
}

export async function restoreAdminLogin() {
    return (await restoreSession('admin')) ? getAdminProfile() : null;
}

export const sendSms = (phone, purpose) => postAuth('/sms-verifications', { phone, purpose });
export const findAdminId = (payload) => postAuth('/admin/find-id', payload);
export const verifyReset = (payload) => postAuth('/admin/password-reset/verify', payload);
export const confirmReset = (payload) => api.post('/auth/admin/password-reset/confirm', payload, publicRequest);
export const requestDriverIdentity = (serviceType) => postAuth('/driver/identity/requests', { serviceType });

export async function verifyDriverIdentity(authRequestId) {
    await startSession('driver', 'driver-verify', { authRequestId });
}
