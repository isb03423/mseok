import { flushPromises, mount } from '@vue/test-utils';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { createMemoryHistory, createRouter } from 'vue-router';
import { createAdminDemoAuth } from '../api/adminDemoAuth.js';
import * as client from '../api/client.js';
import * as operations from '../api/operations.js';
import AdminConsoleHeader from '../components/AdminConsoleHeader.vue';
import LivestockManagerPanel from '../components/LivestockManagerPanel.vue';
import AdminConsole from '../layouts/AdminConsole.vue';
import * as feedback from '../utils/feedback.js';
import AdminUserManagementView from '../views/AdminUserManagementView.vue';

// 모든 자료는 합성 자료입니다.
const manager = (userId, extra) => ({
    userId, userName: '합성 담당자' + userId, phone: '01000000000', facilityId: 2,
    facilityName: '합성 축산시설', active: true, ...extra,
});
const FACILITIES = [
    { facilityId: 2, facilityName: '합성 축산시설', region: '합성 지역' },
    { facilityId: 3, facilityName: '합성 축산시설 둘', region: null },
];

function fakeManagement(items = [manager(1)]) {
    return {
        list: vi.fn(async () => items),
        facilities: vi.fn(async () => FACILITIES),
        create: vi.fn(async () => manager(9)),
        update: vi.fn(async () => manager(1)),
    };
}

beforeEach(() => {
    vi.stubEnv('VITE_API_MODE', 'api');
    vi.spyOn(feedback, 'showToast').mockImplementation(() => {});
});
afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllEnvs();
    sessionStorage.clear();
});

const byText = (view, text) => view.findAll('button').find((item) => item.text() === text);
async function mountPanel(management) {
    const view = mount(LivestockManagerPanel, { props: { management } });
    await flushPromises();
    return view;
}
async function fill(view, phone) {
    await byText(view, '관리자 등록').trigger('click');
    await view.get('[aria-label="관리자 이름"]').setValue('합성 신규');
    await view.get('[aria-label="관리자 전화번호"]').setValue(phone);
    await view.get('[aria-label="담당 축산관계시설"]').setValue(3);
}

describe('축산관계시설 관리자 관리', () => {
    it('이름, 전화번호, 시설을 입력해 한 번만 등록하고 목록을 다시 조회한다', async () => {
        const management = fakeManagement();
        let done;
        management.create.mockImplementation(() => new Promise((resolve) => { done = resolve; }));
        const view = await mountPanel(management);
        expect(view.get('tbody').text()).toContain('합성 담당자1');
        await fill(view, '01000000009');
        await byText(view, '등록').trigger('click');
        await view.get('form').trigger('submit');
        expect(management.create).toHaveBeenCalledExactlyOnceWith(
            { userName: '합성 신규', phone: '01000000009', facilityId: 3 });
        done();
        await flushPromises();
        expect(management.list).toHaveBeenCalledTimes(2);
        expect(view.find('form').exists()).toBe(false);
    });

    it('잘못된 전화번호는 요청 없이 안내한다', async () => {
        const management = fakeManagement();
        const view = await mountPanel(management);
        await fill(view, '0111234567');
        await byText(view, '등록').trigger('click');
        expect(management.create).not.toHaveBeenCalled();
        expect(view.get('.app-confirm-dialog').text()).toContain('010으로 시작하는 11자리');
    });

    it('서버가 준 중복 번호 안내를 창에 보여 준다', async () => {
        const management = fakeManagement();
        management.create.mockRejectedValue({ response: { status: 409, data: { detail: '이미 등록된 휴대전화 번호입니다.' } } });
        const view = await mountPanel(management);
        await fill(view, '01000000009');
        await byText(view, '등록').trigger('click');
        await flushPromises();
        expect(view.get('.app-confirm-dialog').text()).toContain('이미 등록된 휴대전화 번호입니다.');
    });

    it('시설 변경은 시설만 보낸다', async () => {
        const management = fakeManagement();
        const view = await mountPanel(management);
        await byText(view, '시설 변경').trigger('click');
        await view.get('[aria-label="담당 축산관계시설"]').setValue(3);
        await byText(view, '변경').trigger('click');
        await flushPromises();
        expect(management.update).toHaveBeenCalledExactlyOnceWith(1, { facilityId: 3 });
    });

    it('사용 중지는 확인창을 거치고 다시 사용은 바로 요청한다', async () => {
        const management = fakeManagement([manager(1), manager(2, { active: false })]);
        const view = await mountPanel(management);
        await byText(view, '사용 중지').trigger('click');
        expect(management.update).not.toHaveBeenCalled();
        await view.get('.app-confirm-dialog__button--danger').trigger('click');
        await flushPromises();
        expect(management.update).toHaveBeenLastCalledWith(1, { active: false });
        await byText(view, '다시 사용').trigger('click');
        await flushPromises();
        expect(management.update).toHaveBeenLastCalledWith(2, { active: true });
        expect(management.update).toHaveBeenCalledTimes(2);
    });

    it('빈 목록, 조회 실패와 재시도, 페이지 이동을 처리한다', async () => {
        const management = fakeManagement(Array.from({ length: 11 }, (_, index) => manager(index + 1)));
        management.list.mockRejectedValueOnce(new Error('합성 실패'));
        const view = await mountPanel(management);
        await view.get('.inline-feedback__retry').trigger('click');
        await flushPromises();
        expect(view.findAll('tbody tr')).toHaveLength(10);
        await byText(view, '2').trigger('click');
        expect(view.get('tbody').text()).toContain('합성 담당자11');
        view.unmount();
        const empty = await mountPanel(fakeManagement([]));
        expect(empty.text()).toContain('등록된 축산관계시설 관리자가 없습니다.');
    });

    it('사용자 관리 화면은 별도 구역으로 표시한다', async () => {
        const view = mount(AdminUserManagementView, { props: { management: {
            list: () => [], livestock: fakeManagement(),
        } } });
        await flushPromises();
        expect(view.findComponent(LivestockManagerPanel).text()).toContain('합성 담당자1');
    });

    it('시연 모드는 통합관리자만 등록, 변경, 중지할 수 있다', () => {
        const auth = createAdminDemoAuth();
        expect(() => auth.listLivestockManagers('hub001')).toThrow('권한');
        const [first] = auth.livestockFacilities('admin001');
        const draft = { userName: '합성 신규', phone: '01000000009', facilityId: first.facilityId };
        const created = auth.createLivestockManager('admin001', draft);
        expect(created).toMatchObject({ ...draft, facilityName: first.facilityName, active: true });
        expect(() => auth.createLivestockManager('admin001', draft)).toThrow('이미 등록된');
        auth.updateLivestockManager('admin001', created.userId, { active: false });
        expect(auth.listLivestockManagers('admin001')).toEqual([{ ...created, active: false }]);
    });
});

describe('방역 미이행 알림', () => {
    const alertItem = (notificationId, category) => ({
        notificationId, category, title: '소독 이력 없음', message: '합성 알림', severity: 'WARNING', isRead: false,
    });
    let stream;
    let toasts;
    let getData;

    async function mountConsole(role, items = []) {
        vi.spyOn(client, 'getAccessToken').mockReturnValue('admin-token');
        vi.spyOn(operations, 'subscribeNotifications').mockImplementation((options) => {
            stream = options;
            return { close: vi.fn(), setLastEventId: vi.fn() };
        });
        toasts = vi.spyOn(feedback, 'showEventNotification').mockReturnValue({ close: vi.fn() });
        vi.spyOn(operations, 'loadNotifications').mockResolvedValue(
            { items, unreadCount: items.length, latestNotificationId: items[0]?.notificationId ?? 0 });
        vi.spyOn(operations, 'markNotificationRead').mockResolvedValue();
        vi.spyOn(operations, 'loadDashboard').mockRejectedValue(new Error('합성'));
        getData = vi.spyOn(operations, 'getData').mockImplementation(async (path) => {
            if (path === '/biosecurity-violations') {
                return { items: [], pageInfo: { totalElements: 14, totalPages: 2 } };
            }
            if (path === '/admin/biosecurity-violations/summary') return { kpi: {}, byType: [] };
            return { items: [], pageInfo: { totalElements: 0, totalPages: 0 } };
        });
        const router = createRouter(
            { history: createMemoryHistory(), routes: [{ path: '/', component: { template: '<div />' } }] });
        await router.push('/');
        const view = mount(AdminConsole, {
            props: { account: { name: '합성 관리자', role } },
            global: { plugins: [router], stubs: { ConsoleChart: true }, provide: { 'app-theme': { isDark: false } } },
        });
        await flushPromises();
        return view;
    }
    const headerClick = async (view) => {
        const header = view.getComponent(AdminConsoleHeader);
        header.vm.$emit('select-alert', header.props('alerts')[0]);
        await flushPromises();
    };
    const push = async (item) => {
        stream.onEvent({ id: String(item.notificationId), event: 'notification', data: JSON.stringify(item) });
        await flushPromises();
    };
    const count = (path) => getData.mock.calls.filter(([called]) => called === path).length;

    it('제목과 관계없이 헤더 목록에서 탐지 화면으로 이동한다', async () => {
        const view = await mountConsole('CONTROL_ADMIN', [alertItem(5, 'VIOLATION')]);
        await headerClick(view);
        expect(view.get('h1').text()).toBe('방역 미이행 탐지');
        view.unmount();
    });

    it('알림 팝업을 눌러도 탐지 화면으로 이동한다', async () => {
        const view = await mountConsole('CONTROL_ADMIN');
        await push(alertItem(6, 'VIOLATION'));
        toasts.mock.calls[0][0].onClick();
        await flushPromises();
        expect(view.get('h1').text()).toBe('방역 미이행 탐지');
        view.unmount();
    });

    it('category 없는 알림은 제목 규칙대로 이동한다', async () => {
        const view = await mountConsole('CONTROL_ADMIN', [alertItem(5, undefined)]);
        await headerClick(view);
        expect(view.get('h1').text()).toBe('종합현황');
        view.unmount();
    });

    it('거점 관리자의 VIOLATION 알림은 기존 제목 규칙대로 이동한다', async () => {
        const view = await mountConsole('HUB_ADMIN', [{ ...alertItem(5, 'VIOLATION'), title: '필증 확인 요청' }]);
        await headerClick(view);
        expect(view.get('h1').text()).toBe('번호판 인식·필증 작성');
        view.unmount();
    });

    it('새 VIOLATION 알림이 오면 검색 조건과 페이지를 유지한 채 목록과 집계를 다시 조회한다', async () => {
        const view = await mountConsole('CONTROL_ADMIN', [alertItem(5, 'VIOLATION')]);
        await headerClick(view);
        const violations = view.get('.admin-violations');
        await violations.get('[aria-label="탐지 차량번호 검색"]').setValue('00가0001');
        await violations.get('form').trigger('submit');
        await flushPromises();
        await byText(violations, '2').trigger('click');
        await flushPromises();
        await violations.get('[aria-label="탐지 차량번호 검색"]').setValue('입력 중');
        const before = [count('/biosecurity-violations'), count('/admin/biosecurity-violations/summary')];
        await push(alertItem(6, 'FACILITY'));
        expect(count('/biosecurity-violations')).toBe(before[0]);
        await push(alertItem(7, 'VIOLATION'));
        expect(count('/biosecurity-violations')).toBe(before[0] + 1);
        expect(count('/admin/biosecurity-violations/summary')).toBe(before[1] + 1);
        expect(getData.mock.calls.findLast(([path]) => path === '/biosecurity-violations')[1])
            .toEqual({ page: 1, size: 7, plateNumber: '00가0001' });
        expect(violations.get('[aria-label="탐지 차량번호 검색"]').element.value).toBe('입력 중');
        view.unmount();
    });

    it('공유 탭은 헤더 알림 조회가 실패해도 탐지 신호와 재연결 시 화면을 갱신한다', async () => {
        const view = await mountConsole('CONTROL_ADMIN', [alertItem(5, 'VIOLATION')]);
        await headerClick(view);
        vi.mocked(operations.loadNotifications).mockRejectedValue(new Error('합성 알림 조회 실패'));
        const listPath = '/biosecurity-violations';
        const summaryPath = '/admin/biosecurity-violations/summary';

        // 다른 탭의 탐지 이벤트만 받은 상태에서도 목록과 집계에 저장된 최신 결과가 표시됩니다.
        getData.mockImplementationOnce(async () => ({ items: [], pageInfo: { totalElements: 15, totalPages: 3 } }));
        stream.onSharedEvent({ event: 'notification', id: '6', category: 'VIOLATION' });
        await flushPromises();
        expect(view.get('#violation-results-title').text()).toContain('전체 15건');
        expect(count(listPath)).toBe(2);
        expect(count(summaryPath)).toBe(2);

        // 재전송할 이벤트가 없더라도 연결이 복구되면 끊긴 동안의 변경을 다시 조회합니다.
        stream.onError(new Error('합성 연결 끊김'));
        stream.onSharedOpen();
        await flushPromises();
        expect(count(listPath)).toBe(3);
        expect(count(summaryPath)).toBe(3);
        view.unmount();
    });
});
