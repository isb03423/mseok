import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { flushPromises } from '@vue/test-utils';
import * as sse from '../api/sse.js';
import * as client from '../api/client.js';
import { openSharedSseStream } from '../api/sharedSse.js';
import { subscribeNotifications, subscribePlateEvents } from '../api/operations.js';

// 같은 이름의 잠금은 한 탭만 획득할 수 있고, 채널 메시지는 다른 탭에만 도착합니다.
function mockBrowserSharing() {
    const channels = new Map();
    const queues = new Map();
    class Channel {
        constructor(name) {
            this.name = name;
            if (!channels.has(name)) channels.set(name, new Set());
            channels.get(name).add(this);
        }

        postMessage(data) {
            for (const peer of channels.get(this.name)) {
                if (peer !== this) queueMicrotask(() => peer.onmessage?.({ data }));
            }
        }

        close() {
            channels.get(this.name).delete(this);
        }
    }

    const request = (name, { signal }, callback) => {
        const queue = queues.get(name) ?? Promise.resolve();
        const pending = queue.then(() => {
            if (!signal.aborted) return callback();
        });
        queues.set(name, pending.catch(() => {}));
        return pending;
    };
    vi.stubGlobal('BroadcastChannel', Channel);
    Object.defineProperty(navigator, 'locks', { value: { request }, configurable: true });
}

describe('탭 간 SSE 공유', () => {
    let open;
    let handles;
    let originalLocks;

    beforeEach(() => {
        originalLocks = Object.getOwnPropertyDescriptor(navigator, 'locks');
        mockBrowserSharing();
        handles = [];
        vi.spyOn(client, 'getAccessToken').mockReturnValue('synthetic-token');
        open = vi.spyOn(sse, 'openSseStream').mockImplementation(() => ({ close: vi.fn(), setLastEventId: vi.fn() }));
    });

    afterEach(async () => {
        handles.forEach((handle) => handle.close());
        await flushPromises();
        if (originalLocks) Object.defineProperty(navigator, 'locks', originalLocks);
        else delete navigator.locks;
        vi.unstubAllGlobals();
        vi.restoreAllMocks();
    });

    it('같은 시설 구독은 연결 하나를 공유하고 다른 시설은 별도로 연결하며 대표 탭 종료 시 이어받는다', async () => {
        const incoming = vi.fn();
        const connected = vi.fn();
        const first = subscribePlateEvents(1, {});
        const second = subscribePlateEvents(1, { onEvent: incoming, onOpen: connected });
        const otherFacility = subscribePlateEvents(2, {});
        handles.push(first, second, otherFacility);
        await flushPromises();
        expect(open).toHaveBeenCalledTimes(2);

        const leader = open.mock.calls[0][1];
        leader.onOpen();
        leader.onEvent({ event: 'plate-event', data: JSON.stringify({
            eventId: 17, recognizedAt: '2026-12-22T15:00:00+09:00', plateNumber: '00가0000',
        }) });
        await flushPromises();
        expect(connected).toHaveBeenCalledTimes(1);
        expect(incoming).toHaveBeenCalledWith({ event: 'plate-event', data: JSON.stringify({
            eventId: 17, recognizedAt: '2026-12-22T15:00:00+09:00',
        }) });

        first.close();
        await flushPromises();
        expect(open.mock.results[0].value.close).toHaveBeenCalledTimes(1);
        expect(open).toHaveBeenCalledTimes(3);
        expect(open.mock.calls[2][0]).toBe('/hub/plate-events/stream?facilityId=1');
    });

    it('같은 계정의 알림은 공유하되 다른 계정은 별도로 인증하고 다른 탭에는 갱신 신호만 보낸다', async () => {
        const account = { userId: 1, role: 'HUB_ADMIN', facilityId: 7 };
        const updated = vi.fn();
        const leader = subscribeNotifications({ initialLastEventId: '12' }, account);
        const follower = subscribeNotifications({ initialLastEventId: '12', onSharedEvent: updated }, account);
        const other = subscribeNotifications({}, { ...account, userId: 2 });
        handles.push(leader, follower, other);
        await flushPromises();
        expect(open).toHaveBeenCalledTimes(2);
        // 업무 화면이 알림 종류로 갱신 여부를 판단하고, 알림 본문은 각 탭에서 직접 조회합니다.
        open.mock.calls[0][1].onEvent({
            event: 'notification', id: '13', data: JSON.stringify({ category: 'VIOLATION', message: '합성 알림' }),
        });
        await flushPromises();
        expect(updated).toHaveBeenCalledExactlyOnceWith({ event: 'notification', id: '13', category: 'VIOLATION' });
        follower.setLastEventId(13);
        leader.close();
        await flushPromises();
        expect(open).toHaveBeenCalledTimes(3);
        expect(open.mock.calls[2][1].initialLastEventId).toBe('13');
    });

    it('카메라 상태는 공유하지만 대표 탭의 만료된 재생 세션은 다른 탭에 전달하지 않는다', async () => {
        const options = { authenticated: false, forwardEvent: (event) => event.event === 'message' ? event : null };
        const onEvent = vi.fn();
        const first = openSharedSseStream('/session-one/detections.sse', 'camera:1:1', options);
        const second = openSharedSseStream('/session-two/detections.sse', 'camera:1:1', { ...options, onEvent });
        handles.push(first, second);
        await flushPromises();
        expect(open).toHaveBeenCalledTimes(1);
        const message = { event: 'message', data: '{"recognitionReady":true}' };
        open.mock.calls[0][1].onEvent(message);
        open.mock.calls[0][1].onEvent({ event: 'expired', data: '{}' });
        await flushPromises();
        expect(onEvent).toHaveBeenCalledExactlyOnceWith(message);
        first.close();
        await flushPromises();
        expect(open.mock.calls[1][0]).toBe('/session-two/detections.sse');
    });

    it('대표 탭의 인증이 만료되면 그 탭만 종료하고 남은 탭이 자신의 세션으로 연결한다', async () => {
        const firstError = vi.fn();
        const secondError = vi.fn();
        const first = subscribePlateEvents(1, { onAuthError: firstError });
        const second = subscribePlateEvents(1, { onAuthError: secondError });
        handles.push(first, second);
        await flushPromises();
        open.mock.calls[0][1].onAuthError(new Error('expired'));
        await flushPromises();
        expect(firstError).toHaveBeenCalledTimes(1);
        expect(secondError).not.toHaveBeenCalled();
        expect(open).toHaveBeenCalledTimes(2);
    });

    it('Web Locks를 지원하지 않는 환경에서는 기존 독립 SSE 연결을 사용한다', () => {
        Object.defineProperty(navigator, 'locks', { value: undefined, configurable: true });
        handles.push(subscribePlateEvents(1, {}));
        expect(open).toHaveBeenCalledTimes(1);
    });

    it('인증을 잃은 대기 탭은 대표 연결을 점유하지 않는다', async () => {
        const first = subscribePlateEvents(1, {});
        const onAuthError = vi.fn();
        const second = subscribePlateEvents(1, { onAuthError });
        handles.push(first, second);
        await flushPromises();
        vi.mocked(client.getAccessToken).mockReturnValue(null);
        first.close();
        await flushPromises();
        expect(onAuthError).toHaveBeenCalledTimes(1);
        expect(open).toHaveBeenCalledTimes(1);
    });
});
