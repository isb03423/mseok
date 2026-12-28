import { api, apiMessage, restoreSession, startSession } from './client.js';
import { getData, loadAllPages, postData } from './operations.js';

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
    return adminProfile(user);
}

function adminProfile(user) {
    return {
        id: user.loginId,
        userId: user.userId,
        role: user.role,
        organization: user.organizationName || user.facilityName,
        name: user.userName,
        phone: user.phone ?? user.phoneNumber ?? '',
        facilityId: user.facilityId,
        facilityAddress: user.facilityAddress,
        facilityRegion: user.facilityRegion,
    };
}

export async function updateAdminProfile({ name, phone }) {
    const { data } = await api.patch('/auth/me', { userName: name, phone });
    return adminProfile(data);
}

export const changeAdminPassword = ({ currentPassword, password }) =>
    api.post('/auth/me/password', { currentPassword, newPassword: password });

export async function listAdminUsers(signal) {
    const list = await loadAllPages((params, requestSignal) => getData('/admin/users', params, requestSignal), {}, signal);
    return list.items.map(adminProfile);
}

export const listAdminHubs = (signal) => getData('/admin/users/hubs', {}, signal);

export async function createAdminUser({ id, name, phone, organization, role, facilityId, password }) {
    const user = await postData('/admin/users', {
        loginId: id, userName: name, phone, organizationName: organization, role,
        facilityId: role === 'HUB_ADMIN' ? facilityId : null, password,
    });
    return adminProfile(user);
}

export async function changeAdminUserRole(userId, role, facilityId) {
    const { data } = await api.patch('/admin/users/' + userId + '/role', {
        role, facilityId: role === 'HUB_ADMIN' ? facilityId : null,
    });
    return adminProfile(data);
}

export async function listLivestockManagers(signal) {
    const list = await loadAllPages(
        (params, requestSignal) => getData('/admin/livestock-managers', params, requestSignal), {}, signal);
    return list.items;
}

export const listLivestockFacilities = (signal) => getData('/admin/livestock-managers/facilities', {}, signal);

export const createLivestockManager = ({ userName, phone, facilityId }) =>
    postData('/admin/livestock-managers', { userName, phone, facilityId });

// 보내지 않은 항목은 서버가 바꾸지 않습니다.
export async function updateLivestockManager(userId, { facilityId, active }) {
    const { data } = await api.patch('/admin/livestock-managers/' + userId, { facilityId, active });
    return data;
}

export function accountApiMessage(error, fallback) {
    const status = error.response?.status;
    if ([400, 404, 409, 429, 503].includes(status) && error.response.data?.detail) return error.response.data.detail;
    return apiMessage(error, fallback);
}

export async function restoreAdminLogin() {
    return (await restoreSession('admin')) ? getAdminProfile() : null;
}

export const requestAdminPasswordIdentity = (loginId) => postAuth('/admin/password-reset/identity/requests', { loginId });
export const verifyAdminPasswordIdentity = (authRequestId) => postAuth('/admin/password-reset/identity/verify', { authRequestId });
export const confirmReset = (payload) => api.post('/auth/admin/password-reset/confirm', payload, publicRequest);
export const requestDriverIdentity = (serviceType) => postAuth('/driver/identity/requests', { serviceType });

export async function verifyDriverIdentity(authRequestId) {
    await startSession('driver', 'driver-verify', { authRequestId });
}

export const requestLivestockIdentity = () => postAuth('/livestock/identity/requests');

export async function verifyLivestockIdentity(authRequestId) {
    await startSession('livestock', 'livestock-verify', { authRequestId });
}
