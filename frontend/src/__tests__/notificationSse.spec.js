import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ref, shallowRef, nextTick } from 'vue';
import { flushPromises, mount } from '@vue/test-utils';
import { createMemoryHistory, createRouter } from 'vue-router';
import { parseSseBuffer, openSseStream } from '../api/sse.js';
import * as client from '../api/client.js';
import * as operations from '../api/operations.js';
import * as feedback from '../utils/feedback.js';
import { useNotificationStream } from '../composables/useNotificationStream.js';
import AdminConsole from '../layouts/AdminConsole.vue';
import AdminConsoleHeader from '../components/AdminConsoleHeader.vue';

function streamFromChunks(chunks) {
    const encoder = new TextEncoder();
    let index = 0;
    return new ReadableStream({
        pull(controller) {
            if (index < chunks.length) {
                controller.enqueue(encoder.encode(chunks[index++]));
            } else {
                controller.close();
            }
        },
    });
}

function controlledStream() {
    const encoder = new TextEncoder();
    let streamController;
    const stream = new ReadableStream({
        start(controller) {
            streamController = controller;
        },
    });
    return {
        stream,
        push(text) {
            streamController.enqueue(encoder.encode(text));
        },
        close() {
            streamController.close();
        },
    };
}

describe('SSE 메시지 파서', () => {
    it('분할된 청크, 하트비트 주석, CRLF 개행과 다중 data 줄을 정확히 파싱한다', () => {
        const first = parseSseBuffer(': heartbeat\r\n\r\nid: 42\r\nevent: notification\r\ndata: {"notificationId":');
        expect(first.events).toEqual([]);
        expect(first.remainder).toContain('id: 42');

        const second = parseSseBuffer(
            first.remainder + '42}\r\n\r\nid: 43\nevent: notice\ndata: line1\ndata: line2\n\n',
        );
        expect(second.remainder).toBe('');
        expect(second.events).toEqual([
            { id: '42', event: 'notification', data: '{"notificationId":42}' },
            { id: '43', event: 'notice', data: 'line1\nline2' },
        ]);
    });
});

describe('fetch 기반 SSE 클라이언트', () => {
    beforeEach(() => {
        vi.useFakeTimers();
    });

    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('Authorization Bearer와 Last-Event-ID를 전송하고 끊기면 마지막 이벤트 ID로 자동 재연결한다', async () => {
        vi.spyOn(client, 'getAccessToken').mockReturnValue('access-1');
        const received = [];
        const calls = [];
        const secondStream = controlledStream();

        const fetchImpl = vi.fn(async (url, init) => {
            calls.push({ url, headers: { ...init.headers } });
            if (calls.length === 1) {
                return {
                    ok: true,
                    status: 200,
                    body: streamFromChunks([
                        'event: connected\ndata: {"unreadCount":1}\n\n',
                        'id: 101\nevent: notification\ndata: {"notificationId":101}\n\n',
                    ]),
                };
            }
            return { ok: true, status: 200, body: secondStream.stream };
        });

        const handle = openSseStream('/notifications/stream', {
            initialLastEventId: '100',
            retryDelays: [500, 1000],
            fetchImpl,
            onEvent: (event) => received.push(event),
        });

        await flushPromises();
        expect(calls[0].url).toBe('/api/notifications/stream');
        expect(calls[0].headers.Authorization).toBe('Bearer access-1');
        expect(calls[0].headers['Last-Event-ID']).toBe('100');
        expect(received).toHaveLength(2);

        // 첫 스트림이 EOF로 종료되었으므로 지수 백오프 후 Last-Event-ID: 101로 재연결해야 한다.
        await vi.advanceTimersByTimeAsync(500);
        await flushPromises();

        expect(calls).toHaveLength(2);
        expect(calls[1].headers['Last-Event-ID']).toBe('101');
        handle.close();
        secondStream.close();
    });

    it('HTTP 성공 후 스트림이 즉시 종료되면 재시도 간격을 늘린다', async () => {
        vi.spyOn(client, 'getAccessToken').mockReturnValue('access-1');
        const fetchImpl = vi.fn(async () => ({
            ok: true, status: 200, body: streamFromChunks(['event: connected\ndata: {}\n\n']),
        }));
        const handle = openSseStream('/notifications/stream', { retryDelays: [100, 200, 400], fetchImpl });
        await flushPromises();
        expect(fetchImpl).toHaveBeenCalledTimes(1);
        await vi.advanceTimersByTimeAsync(100);
        expect(fetchImpl).toHaveBeenCalledTimes(2);
        await vi.advanceTimersByTimeAsync(100);
        expect(fetchImpl).toHaveBeenCalledTimes(2);
        await vi.advanceTimersByTimeAsync(100);
        expect(fetchImpl).toHaveBeenCalledTimes(3);
        handle.close();
    });

    it('401 만료 응답 시 토큰을 갱신하고 새 Bearer 토큰으로 즉시 재연결한다', async () => {
        let currentToken = 'expired-token';
        vi.spyOn(client, 'getAccessToken').mockImplementation(() => currentToken);
        const refresh = vi.spyOn(client, 'refreshAccessToken').mockImplementation(async () => {
            currentToken = 'refreshed-token';
            return currentToken;
        });

        const live = controlledStream();
        const fetchImpl = vi.fn(async (_url, init) => {
            if (init.headers.Authorization === 'Bearer expired-token') {
                return { ok: false, status: 401, body: null };
            }
            return { ok: true, status: 200, body: live.stream };
        });

        const handle = openSseStream('/notifications/stream', {
            initialLastEventId: '55',
            fetchImpl,
        });

        await flushPromises();
        expect(refresh).toHaveBeenCalledWith('expired-token');
        expect(fetchImpl).toHaveBeenCalledTimes(2);
        expect(fetchImpl.mock.calls[1][1].headers.Authorization).toBe('Bearer refreshed-token');
        expect(fetchImpl.mock.calls[1][1].headers['Last-Event-ID']).toBe('55');

        handle.close();
        live.close();
    });

    it('403 권한 거부 응답 시 무한 재연결을 중단한다', async () => {
        vi.spyOn(client, 'getAccessToken').mockReturnValue('driver-token');
        const onAuthError = vi.fn();
        const fetchImpl = vi.fn(async () => ({ ok: false, status: 403, body: null }));

        const handle = openSseStream('/notifications/stream', {
            retryDelays: [100],
            fetchImpl,
            onAuthError,
        });

        await flushPromises();
        await vi.advanceTimersByTimeAsync(1000);
        expect(fetchImpl).toHaveBeenCalledTimes(1);
        expect(onAuthError).toHaveBeenCalledTimes(1);
        handle.close();
    });
});

describe('헤더 알림 실시간 스트림 컴포저블', () => {
    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('신규 알림 수신 시 중복 제거 후 목록·미읽음 건수를 갱신하고 중요도별 알림을 표시한다', async () => {
        vi.spyOn(client, 'getAccessToken').mockReturnValue('admin-token');
        const notifySpy = vi.spyOn(feedback, 'showEventNotification').mockReturnValue({ close: vi.fn() });
        const warningSpy = vi.spyOn(feedback, 'showConnectionWarning').mockReturnValue({ close: vi.fn() });

        let capturedOptions;
        const streamClose = vi.fn();
        const setLastEventId = vi.fn();
        vi.spyOn(operations, 'subscribeNotifications').mockImplementation((options) => {
            capturedOptions = options;
            return { close: streamClose, setLastEventId };
        });

        const notifications = {
            data: shallowRef({
                unreadCount: 1,
                latestNotificationId: 25,
                items: [{ notificationId: 10, title: '기존 알림', severity: 'INFO', isRead: false }],
            }),
            pending: ref(false),
            error: ref(''),
            retry: vi.fn(),
        };
        const onSelectAlert = vi.fn();

        let connectionMessage;
        const wrapper = mount({
            setup() {
                ({ connectionMessage } = useNotificationStream({ enabled: () => true, notifications, onSelectAlert }));
                return () => null;
            },
        });

        // 발생 시각순 목록에서 빠진 과거 알림 ID까지 반영한 서버 연결 기준값을 사용한다.
        expect(capturedOptions.initialLastEventId).toBe('25');

        // 이미 조회된 ID(10)가 다시 오면 중복 반영하지 않는다.
        capturedOptions.onEvent({
            id: '10',
            event: 'notification',
            data: JSON.stringify({ notificationId: 10, title: '기존 알림', severity: 'INFO', isRead: false }),
        });
        expect(notifications.data.value.items).toHaveLength(1);
        expect(notifySpy).not.toHaveBeenCalled();

        // 신규 CRITICAL 알림(26) 수신 시 선두 추가, unreadCount 증가, 이벤트 알림 표시
        capturedOptions.onEvent({
            id: '26',
            event: 'notification',
            data: JSON.stringify({
                notificationId: 26,
                title: '설비 상태 확인 요청',
                message: '분사 압력이 임계치 미만입니다.',
                severity: 'CRITICAL',
                isRead: false,
            }),
        });
        await nextTick();

        expect(notifications.data.value.unreadCount).toBe(2);
        expect(notifications.data.value.items[0].notificationId).toBe(26);
        expect(notifications.data.value.latestNotificationId).toBe(26);
        expect(setLastEventId).toHaveBeenLastCalledWith(26);
        expect(notifySpy).toHaveBeenCalledWith(
            expect.objectContaining({
                title: '설비 상태 확인 요청',
                message: '분사 압력이 임계치 미만입니다.',
                severity: 'CRITICAL',
            }),
        );

        // 재연결이 반복돼도 팝업 대신 헤더 알림 안의 연결 상태만 갱신한다.
        capturedOptions.onError(new Error('network error'));
        capturedOptions.onOpen();
        capturedOptions.onError(new Error('network error'));
        expect(warningSpy).not.toHaveBeenCalled();
        expect(connectionMessage.value).toContain('다시 연결');
        capturedOptions.onEvent({
            event: 'connected',
            data: JSON.stringify({ connectedAt: '2026-12-17T17:30:00+09:00', unreadCount: 5 }),
        });
        expect(connectionMessage.value).toBe('');
        expect(notifications.data.value.unreadCount).toBe(5);

        // resync 이벤트 수신 시 기존 목록 API 재조회를 요청한다.
        capturedOptions.onEvent({
            event: 'resync',
            data: JSON.stringify({ reason: 'TOO_MANY_MISSED', unreadCount: 60 }),
        });
        expect(notifications.retry).toHaveBeenCalledTimes(1);

        // 언마운트 시 스트림을 해제한다.
        wrapper.unmount();
        expect(streamClose).toHaveBeenCalledTimes(1);
    });

    it('공유 알림 신호를 받은 탭은 자체 조회 결과로 알림 표시와 미읽음 건수를 갱신한다', async () => {
        vi.spyOn(client, 'getAccessToken').mockReturnValue('admin-token');
        const notify = vi.spyOn(feedback, 'showEventNotification').mockReturnValue({ close: vi.fn() });
        let options;
        vi.spyOn(operations, 'subscribeNotifications').mockImplementation((value) => {
            options = value;
            return { close: vi.fn(), setLastEventId: vi.fn() };
        });
        const data = shallowRef({ items: [], unreadCount: 0, latestNotificationId: 12 });
        const notifications = { data, refresh: vi.fn(), retry: vi.fn() };
        const onChange = vi.fn();
        const wrapper = mount({
            setup() {
                useNotificationStream({ enabled: () => true, notifications, account: { userId: 1 }, onChange });
                return () => null;
            },
        });
        options.onSharedEvent({ event: 'notification', id: '13' });
        expect(notifications.refresh).toHaveBeenCalledTimes(1);
        expect(notify).not.toHaveBeenCalled();
        data.value = { items: [{ notificationId: 13, title: '합성 알림', isRead: false }], unreadCount: 1, latestNotificationId: 13 };
        await nextTick();
        expect(notify).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ title: '합성 알림' }));
        options.onSharedEvent({ event: 'notification', id: '13' });
        expect(notifications.refresh).toHaveBeenCalledTimes(1);
        // 업무 목록 갱신 콜백은 공유 탭의 알림, resync, 재연결에도 호출한다.
        options.onSharedEvent({ event: 'resync' });
        options.onSharedOpen();
        expect(onChange).toHaveBeenCalledTimes(4);
        wrapper.unmount();
    });
});

describe('헤더 알림 단건·모두 읽음 처리', () => {
    afterEach(() => {
        vi.restoreAllMocks();
        vi.unstubAllEnvs();
    });

    it('알림 시각을 KST 기준으로 오늘·어제·월일·연월일로 구분해 표시한다', () => {
        const now = new Date('2026-12-17T17:45:00+09:00');
        expect(operations.displayAlertTime('2026-12-17T16:59:00+09:00', now)).toBe('오늘 16:59');
        expect(operations.displayAlertTime('2026-12-16T23:10:00+09:00', now)).toBe('어제 23:10');
        expect(operations.displayAlertTime('2026-12-10T08:05:00+09:00', now)).toBe('12.10 08:05');
        expect(operations.displayAlertTime('2025-12-17T09:00:00+09:00', now)).toBe('2025.12.17 09:00');
    });

    it('읽은 알림 행에 읽음 스타일 클래스를 적용하고 미읽음 건수가 0이면 모두 읽음 버튼을 비활성화한다', async () => {
        const screen = mount(AdminConsoleHeader, {
            props: {
                account: { name: '테스트 관리자', organization: '테스트 기관' },
                roleLabel: '관리자',
                sidebarOpen: false,
                popover: 'alerts',
                alerts: [
                    { id: 1, text: '미읽음 알림', time: '16:59', severity: 'warning', unread: true },
                    { id: 2, text: '읽은 알림', time: '16:10', severity: 'info', unread: false },
                ],
            },
        });

        const items = screen.findAll('.ops-alerts__item');
        expect(items[0].classes()).not.toContain('ops-alerts__item--read');
        expect(items[0].get('.ops-alerts__state').text()).toBe('안 읽음');
        expect(items[1].classes()).toContain('ops-alerts__item--read');
        expect(items[1].get('.ops-alerts__state').text()).toBe('읽음');

        await screen.setProps({ alertsConnectionMessage: '실시간 알림을 다시 연결하고 있습니다.' });
        expect(screen.get('.ops-alerts__connection').text()).toContain('다시 연결');
        expect(screen.get('.ops-header__bell').attributes('title')).toContain('다시 연결');

        const readAllButton = screen.get('.ops-alerts__read-all');
        expect(readAllButton.attributes('disabled')).toBeUndefined();
        await readAllButton.trigger('click');
        expect(screen.emitted('read-all-alerts')).toHaveLength(1);

        await screen.setProps({
            serverUnreadCount: 0,
            alerts: [{ id: 2, text: '읽은 알림', time: '16:10', severity: 'info', unread: false }],
        });
        expect(screen.get('.ops-alerts__read-all').attributes('disabled')).toBeDefined();
        screen.unmount();
    });

    it('알림 클릭 시 단건 읽음 API를, 모두 읽음 클릭 시 일괄 읽음 API를 호출하고 상태를 갱신한다', async () => {
        vi.stubEnv('VITE_API_MODE', 'api');
        vi.spyOn(client, 'getAccessToken').mockReturnValue(null);
        vi.spyOn(operations, 'loadDashboard').mockResolvedValue({});
        vi.spyOn(operations, 'loadNotifications').mockResolvedValue({
            unreadCount: 2,
            items: [
                {
                    notificationId: 101,
                    title: '방역 이행 확인 요청',
                    severity: 'WARNING',
                    isRead: false,
                    createdAt: '2026-12-17T16:59:00+09:00',
                },
                {
                    notificationId: 102,
                    title: '설비 상태 확인 요청',
                    severity: 'CRITICAL',
                    isRead: false,
                    createdAt: '2026-12-17T16:50:00+09:00',
                },
            ],
        });
        const markOne = vi.spyOn(operations, 'markNotificationRead').mockResolvedValue();
        const markAll = vi.spyOn(operations, 'markAllNotificationsRead').mockResolvedValue();

        const memoryRouter = createRouter({
            history: createMemoryHistory(),
            routes: [{ path: '/', component: { template: '<div />' } }],
        });
        await memoryRouter.push('/');
        const wrapper = mount(AdminConsole, {
            props: {
                account: { id: 'admin01', role: 'CONTROL_ADMIN', name: '관리자', organization: '통합관제' },
            },
            global: {
                plugins: [memoryRouter],
                stubs: {
                    AdminConsoleSidebar: true,
                    AdminOverviewView: true,
                    AdminViolationsView: true,
                    AdminDisinfectionFacilitiesView: true,
                },
            },
        });
        await flushPromises();

        expect(wrapper.get('.ops-header__badge').text()).toBe('2');

        // 첫 번째 미읽음 알림 클릭 -> 단건 읽음 API 호출 및 읽음 클래스 적용
        await wrapper.findAll('.ops-alerts__item')[0].trigger('click');
        await flushPromises();
        expect(markOne).toHaveBeenCalledWith(101);
        expect(wrapper.get('.ops-header__badge').text()).toBe('1');
        expect(wrapper.findAll('.ops-alerts__item')[0].classes()).toContain('ops-alerts__item--read');

        // 이미 읽은 알림을 다시 클릭해도 단건 읽음 API를 중복 호출하지 않는다.
        await wrapper.findAll('.ops-alerts__item')[0].trigger('click');
        await flushPromises();
        expect(markOne).toHaveBeenCalledTimes(1);

        // 모두 읽음 클릭 -> 일괄 읽음 API 호출 및 미읽음 배지 제거
        await wrapper.get('.ops-alerts__read-all').trigger('click');
        await flushPromises();
        expect(markAll).toHaveBeenCalledTimes(1);
        expect(wrapper.find('.ops-header__badge').exists()).toBe(false);
        expect(wrapper.findAll('.ops-alerts__item')[1].classes()).toContain('ops-alerts__item--read');
        expect(wrapper.get('.ops-alerts__read-all').attributes('disabled')).toBeDefined();

        wrapper.unmount();
    });
});

describe('토스트와 SSE 알림 중복 방지', () => {
    beforeEach(() => {
        vi.useFakeTimers();
        vi.setSystemTime(new Date('2026-12-17T17:50:00+09:00'));
    });

    afterEach(() => {
        vi.useRealTimers();
    });

    // 관리자 헤더 아래에 작업 토스트와 연결 경고가 같은 알림 카드로 순서대로 쌓이는지 확인합니다.
    it('토스트와 연결 경고를 헤더 아래의 동일한 목록에 순서대로 표시한다', async () => {
        const root = document.createElement('div');
        root.className = 'app-theme';
        const header = document.createElement('header');
        header.className = 'ops-header';
        root.append(header);
        document.body.append(root);
        vi.spyOn(header, 'getBoundingClientRect').mockReturnValue({ bottom: 50 });

        const toast = feedback.showToast('작업 완료 위치 확인');
        const notice = feedback.showConnectionWarning('연결 위치 확인', '테스트 알림');
        const nextToast = feedback.showToast('두 번째 작업 완료');
        await nextTick();

        const stack = root.querySelector('.feedback-stack');
        expect(stack.style.getPropertyValue('--feedback-top')).toBe('62px');
        const items = [...stack.children];
        expect(items).toHaveLength(3);
        expect(items.every((item) => item.matches('.el-notification.right'))).toBe(true);
        expect(items[0].querySelector('.el-notification__title').textContent).toBe('작업 완료');
        expect(items[0].querySelector('.el-notification--success')).not.toBeNull();
        expect(items[0].querySelector('.el-notification__closeBtn')).not.toBeNull();
        expect(items[0].textContent).toContain('작업 완료 위치 확인');
        expect(items[1].textContent).toContain('연결 위치 확인');
        expect(items[2].textContent).toContain('두 번째 작업 완료');

        toast.close();
        notice.close();
        nextToast.close();
        root.remove();
    });

    it('SSE 알림 직후 발생하는 경고 토스트는 생략하고, 직전 경고 토스트는 닫아 SSE 알림만 남긴다', () => {
        const warningBefore = feedback.showToast('번호판 글자를 읽지 못했습니다.', 'warning');
        expect(warningBefore).not.toBeNull();
        const closeSpy = vi.spyOn(warningBefore, 'close');

        vi.advanceTimersByTime(100);
        const sseNotice = feedback.showEventNotification({
            title: '방역 이행 확인 요청',
            message: '출입 건의 방역 판정을 확인해 주세요.',
            severity: 'WARNING',
        });
        expect(closeSpy).toHaveBeenCalledTimes(1);

        // SSE 직후 같은 동작의 경고 토스트는 중복 표시하지 않는다.
        vi.advanceTimersByTime(100);
        expect(feedback.showToast('번호판 글자를 읽지 못했습니다.', 'warning')).toBeNull();

        // 일반 성공 토스트는 그대로 표시된다.
        const successToast = feedback.showToast('저장되었습니다.', 'success');
        expect(successToast).not.toBeNull();

        // 충분한 시간이 지난 뒤의 경고 토스트는 다시 정상 표시된다.
        vi.advanceTimersByTime(2000);
        const laterWarning = feedback.showToast('다시 확인해 주세요.', 'warning');
        expect(laterWarning).not.toBeNull();

        sseNotice?.close?.();
        successToast?.close?.();
        laterWarning?.close?.();
    });

    it('인식 실패 안내는 별도의 관제 이벤트 전후에도 토스트로 표시한다', () => {
        vi.advanceTimersByTime(3000);
        const localToast = feedback.showToast('번호판 글자를 읽지 못했습니다.', 'warning',
            { dedupeWithEvent: false });
        expect(localToast).not.toBeNull();
        const closeSpy = vi.spyOn(localToast, 'close');
        vi.advanceTimersByTime(100);
        const notification = feedback.showEventNotification({
            title: '미등록 차량 감지',
            message: '차량 등록 여부를 확인해 주세요.',
            severity: 'WARNING',
        });
        expect(closeSpy).not.toHaveBeenCalled();
        const nextToast = feedback.showToast('인식된 번호를 확인해 주세요.', 'warning',
            { dedupeWithEvent: false });
        expect(nextToast).not.toBeNull();
        localToast.close();
        nextToast.close();
        notification.close();
    });

    it('닫은 뒤 토큰 갱신이 실패하면 인증 오류를 알리지 않는다', async () => {
        vi.spyOn(client, 'getAccessToken').mockReturnValue('expired-token');
        let failRefresh;
        const refresh = vi.spyOn(client, 'refreshAccessToken')
            .mockReturnValue(new Promise((resolve, reject) => { failRefresh = reject; }));
        const onAuthError = vi.fn();
        const handle = openSseStream('/notifications/stream', {
            fetchImpl: vi.fn(async () => ({ ok: false, status: 401, body: null })),
            onAuthError,
        });

        await flushPromises();
        expect(refresh).toHaveBeenCalled();
        handle.close();
        failRefresh(new Error('refresh failed'));
        await flushPromises();
        expect(onAuthError).not.toHaveBeenCalled();
    });
});
